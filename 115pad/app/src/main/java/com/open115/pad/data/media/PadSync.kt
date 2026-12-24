package com.open115.pad.data.media

import com.open115.pad.util.AppLog as Log
import com.open115.pad.data.FileItem
import com.open115.pad.data.ImageUrlResolver
import com.open115.pad.data.OpenApi
import com.open115.pad.data.PathNode
import com.open115.pad.data.envData
import com.open115.pad.data.envMsg
import com.open115.pad.data.parseFilesResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * 服务器写的那份信号（与流水线端的契约，见那边的 `PAD_SIGNAL.md`）。
 *
 * 只用到 [dirs]/[gone] 两个字段：目录是**115 绝对路径**，App 侧拿它去反查 cid。
 * [codes]/[actors] 是给人看的（日志/排查），另外也是为了服务端解析不出目录时有兜底线索 ——
 * 这一版 App 直接用 dirs，解析不出目录的信号就只记日志。
 */
@Serializable
internal data class PadSignal(
    val v: Int = 1,
    val ts: String = "",
    val source: String = "",
    val run: String = "",
    val codes: List<String> = emptyList(),
    val actors: List<String> = emptyList(),
    val dirs: List<String> = emptyList(),
    val gone: List<String> = emptyList(),
)

/** 一次同步的结果（设置页状态行 + 日志） */
data class PadSyncReport(
    val signals: Int = 0,
    val dirs: Int = 0,
    val gone: Int = 0,
    val note: String,
)

/** 信号目录里的一份信号文件。手动同步让用户先挑一份（[pickCode] 读正文要用） */
data class SignalFileChoice(val name: String, val pickCode: String)

/** 列信号目录的结果。[error] 非空 = 没列成（信号目录没找到 / 网络），[files] 按文件名倒序（新的在前） */
data class SignalFileList(val files: List<SignalFileChoice>, val error: String?)

/**
 * 一份信号里某个目录**跟本地库比对**的结果（手动同步先给用户看"同步过没有"）。
 *
 * 判据是"库里这个目录下有没有条目"（[existing]，零请求：只查已索引的数据）。
 * ★ 只回答"有没有"，不回答"新不新" —— 重刮过的老片库里本来就有条目，也会显示已同步；
 *   想强制重扫就用对话框里的「全部重新同步」，那条路不看这个判据。
 */
data class SignalDirStatus(
    /**
     * 信号文件里的**原始路径**。
     *
     * 挑目录得按它来（[PadSync.applySignal] 的 onlyPaths 对照的就是信号里的原始字符串）：
     * 库根的写法不统一（`/媒体库根` 与 `媒体库根` 都可能），[path] 是换算成库里那套写法之后的，
     * 两者不一定相等 —— 拿 [path] 去挑会一个都挑不中。
     */
    val raw: String,
    /** 落在库里的写法（与库里行一致）；不在任何库根下时是原样路径 */
    val path: String,
    /** 归属的库名。空 = 这个路径不在任何媒体库里，同步会被忽略 */
    val libraryName: String,
    /** 库里这个目录下现有的影片数（顶层条目） */
    val existing: Int,
) {
    val inLibrary: Boolean get() = libraryName.isNotEmpty()
    val synced: Boolean get() = inLibrary && existing > 0
}

/** 手动同步的比对结果：这份信号里的目录各自同步过没有 */
data class SignalInspection(
    val name: String,
    val dirs: List<SignalDirStatus>,
    /** 库根比这批目录深时的具体建议（见 [rootLiftHint]），没有就是 null */
    val hint: String? = null,
) {
    /** 需要同步的（在库内、但库里还没条目） */
    val pending: List<SignalDirStatus> get() = dirs.filter { it.inLibrary && !it.synced }
    val syncedCount: Int get() = dirs.count { it.synced }
    val outsideCount: Int get() = dirs.count { !it.inLibrary }

    /**
     * 全部落在库外 —— 刮削目录结构改过（多一层/少一层）时就是这个样子。
     *
     * 这种时候 [pending] 一定是空的（库外的不算待同步），**不能**据此说"已同步"：
     * 早先的判据只看 pending，于是"5 个目录全在库外"也会得出"都已同步"，用户看一眼就放弃排查了。
     */
    val outsideOnly: Boolean get() = dirs.isNotEmpty() && outsideCount == dirs.size

    /**
     * ★ 必须**全部在库内**、且都已有条目才算"都已同步"。
     *
     * 只看 `pending.isEmpty()` 是不够的：库外目录不计入 pending，会让"一个都认不出"和
     * "全都同步过"长得一样 —— 而这两种情况的下一步动作正好相反。
     */
    val allSynced: Boolean get() = dirs.isNotEmpty() && pending.isEmpty() && outsideCount == 0
}

internal val padSignalJson = Json { ignoreUnknownKeys = true }

/** 读一份信号。格式不对返回 null（调用方会退化成整库快速扫描，见 [PadSync.pollInner]） */
internal fun parseSignal(text: String): PadSignal? =
    runCatching { padSignalJson.decodeFromString<PadSignal>(text) }.getOrNull()

/**
 * [names] 里还没处理过的信号文件名（旧→新）。
 *
 * 名字是服务器给的时间戳（`20260928-103138.json`），所以**字符串比大小即时间序** ——
 * 不需要解析时间、也不受设备时钟影响。[cursor] 为空 = 头一次，全部算新。
 */
internal fun newSignalNames(cursor: String, names: List<String>): List<String> =
    names.filter { it.endsWith(".json") && it > cursor }.sorted()

/**
 * 信号文件名 → 给人看的时间文案。名字是服务器写的时间戳（`20260928-103138.json`），
 * 解析不出来就**原样返回**（不猜、不编一个时间出来）。
 */
internal fun signalFileLabel(name: String): String {
    val m = Regex("""^(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})\.json$""").find(name) ?: return name
    return "${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]} " +
        "${m.groupValues[4]}:${m.groupValues[5]}:${m.groupValues[6]}"
}

/**
 * 路径的**归一化比较键**：去掉首尾斜杠。
 *
 * 115 里同一个目录的写法不统一（`/媒体库根/x` 与 `媒体库根/x` 都有），而信号里是服务器那套写法、
 * 库里存的是用户建库时那套 —— 挑目录时只按字符串比会静默挑不中。纯函数，单测直接打。
 */
internal fun normSignalPath(path: String): String = path.trim().trim('/', ' ')

/**
 * 一条 115 路径落在哪个库里，以及**换算成那个库的路径写法**。
 *
 * ★ 为什么要换算：库里存的路径写法不统一 —— 实测同一个账号下有 `媒体库/子目录/...`（不带前导斜杠）
 *   也有 `/另一个库`（带）。而服务器写的信号永远是 `/媒体库根/...` 这种带前导斜杠的绝对路径。
 *   只比字符串的话，不带斜杠的库会整库匹配不上；即使匹配上，拿服务器那套写法去扫，
 *   写进 `dirPath` 的形式也会跟历史行不一致（同一目录出现两份索引）。
 */
internal data class PathMatch(
    val library: MediaLibraryEntity,
    val path: String,
    /**
     * 这条路径的 cid（**只有按目录名回落时才有**：那边是逐级下钻过来的，cid 已经在手里）。
     *
     * 带上它就不必再让 [PadSync.resolveDirCid] 从库根重新列一遍 —— 那条路的列举只取首页，
     * 库根下几百个目录时同一个目标可能第一次认得出、第二次认不出（典型的"文件明明在，
     * 界面说找不到"）。按完整路径认库时没有这个信息，留空。
     */
    val cid: String? = null,
)

/**
 * 按"去掉前导斜杠再比"的规则找**最长**匹配的库根（库根可能嵌套，
 * 比如 `/媒体库根` 与 `/媒体库根/子目录` 同时存在时，后者才是对的），
 * 并把路径改写成该库根自己的写法。返回 null = 这条路径不在任何库根下（扫不进任何库，丢掉）。
 */
internal fun libraryForPath(path: String, libraries: List<MediaLibraryEntity>): PathMatch? {
    val bare = path.trim().trimEnd('/').trimStart('/')
    if (bare.isEmpty()) return null
    return libraries
        .flatMap { lib -> lib.rootPaths.map { it to lib } }
        .filter { (root, _) ->
            val rb = root.trim().trimEnd('/').trimStart('/')
            rb.isNotEmpty() && (bare == rb || bare.startsWith("$rb/"))
        }
        .maxByOrNull { (root, _) -> root.trim().trimEnd('/').length }
        ?.let { (root, lib) ->
            val r = root.trim().trimEnd('/')
            PathMatch(lib, r + bare.removePrefix(r.trimStart('/')))
        }
}

/**
 * 逐级上溯的候选父路径（`/a/b/c` → `/a/b`、`/a`），[floor] 是下界（库根，含）。
 *
 * 反查 cid 用：目标目录可能还没扫过（新片），但它的上级一定扫过 ——
 * 拿上级的 cid 列一层就能换到目标的 cid。
 */
internal fun ancestorPaths(path: String, floor: String): List<String> {
    val out = mutableListOf<String>()
    val stop = floor.trimEnd('/')
    var cur = path.trimEnd('/').substringBeforeLast('/', "")
    while (cur.isNotEmpty() && cur.length >= stop.length && out.size < 8) {
        out += cur
        if (cur == stop) break
        cur = cur.substringBeforeLast('/', "")
    }
    return out
}

/**
 * 目录名像不像番号：`abc-123`、`ABC-301-C`。
 * 只用于 [rootLiftHint] 把 `failed` / `2048` / `杂物目录` 这类杂物挡在外面。
 */
private val CODE_LIKE = Regex("""^[A-Za-z]{2,6}[-_]?\d{2,5}(?![0-9])""")

/**
 * 库根**比这批目录深**时，给出"把根路径改到哪一层"的具体建议（纯字符串判断，单测直接打）。
 *
 * 现场（用户报的）：媒体库「示例库」的根是 `下载根/刮削输出`，MDCx 改了新建规则后
 * 输出变成 `下载根/<番号>` —— 正好落在库根的**上一级**。这批目录永远进不了这个库（回落也只能
 * 命中 `刮削输出` 里的旧副本），界面上只剩"同步不了了"。用户真正要做的动作是把根路径上提一层，
 * 所以提示里直接写出来，别让他从"不在库内"这四个字里猜。
 *
 * 判据：取每条库外路径的祖先里、**正好是某个库根的上一级**的目录当锚点，多数票胜出；
 * 找不到（真的在别的树里、或者差得不止一层）就不猜 —— 只建议"往上提一层"，
 * 因为那是改刮削结构之后最常见的形态，再往上提会把大片无关目录卷进库里。
 */
internal fun rootLiftHint(outside: List<String>, libraries: List<MediaLibraryEntity>): String? {
    // 只看**像番号的目录名**：库外路径里常混着 `failed`、`2048`、`杂物目录` 这类杂物，
    // 拿它们去推"该把库根提到哪一层"会推出一个很吓人的结论（实测：只有 /下载根/failed 时
    // 也会建议把根改成 下载根）。杂物不参与判断，宁可不提示。
    val paths = outside.map { normSignalPath(it) }
        .filter { p -> p.isNotEmpty() && CODE_LIKE.containsMatchIn(p.substringAfterLast('/')) }
        .distinct().sorted()
    if (paths.isEmpty()) return null
    val roots = libraries.flatMap { lib -> lib.rootPaths.map { normSignalPath(it) to lib.name } }
        .filter { it.first.isNotEmpty() }
    if (roots.isEmpty()) return null
    // 库根的**直接**上一级（空串 = 库根就在账号根下，没有可提的一层）
    fun parentOf(root: String): String = root.substringBeforeLast('/', "")

    fun ancestors(p: String): List<String> {
        val segs = p.split('/').filter { it.isNotEmpty() }
        // 从自己开始往上（自己也可能就是库根的上一级）
        return (segs.size downTo 1).map { segs.take(it).joinToString("/") }
    }

    val votes = LinkedHashMap<String, Int>()
    paths.forEach { p ->
        val hit = ancestors(p).firstOrNull { a -> roots.any { (r, _) -> parentOf(r) == a } }
        if (hit != null) votes[hit] = (votes[hit] ?: 0) + 1
    }
    val anchor = votes.maxByOrNull { it.value }?.key ?: return null
    val root = roots.filter { (r, _) -> parentOf(r) == anchor }
        .maxByOrNull { it.first.length } ?: return null
    // ★ 措辞留余地：库外路径也可能是**原始下载目录**（刮削输出在库内、下载目录在库根上面一层），
    //   那种情况该修的是流水线，不该把库根往上提 —— 所以只说"如果这批就是刮削输出"。
    return "库根「${root.second}」现在是 ${root.first}，比这批目录深一层：" +
        "如果这批目录就是刮削输出（不是原始下载目录），把根路径改成 $anchor 就行" +
        " —— 老片本来就在 $anchor 下面，路径不变、索引不用重建"
}

/**
 * 从列目录返回的祖先链里取**父目录**（给"库根上一级"的信号目录查找用）。
 *
 * ★ 云端那条链**含不含被请求的目录自身不保证**（`FilesScreen.normalizePathChain` 里也按这个前提处理）：
 *   · 末尾就是自己 → 父目录是倒数第二项
 *   · 末尾是父目录（链里不含自己）→ 父目录就是末尾
 *   早先直接取 `path[size-2]`，碰上第二种形态会取到爷爷目录 —— 于是去账号根里找 `.pad_signal`，
 *   结果和"只在库根下找"一样找不到。两种形态都有单测钉住。
 */
internal fun parentOfChain(nodes: List<PathNode>, selfCid: String): PathNode? {
    val clean = nodes.filter { !it.cid.isNullOrEmpty() }
    val last = clean.lastOrNull() ?: return null
    return if (last.cid == selfCid) clean.getOrNull(clean.size - 2) else last
}

/**
 * 流水线同步：把服务器刮削的结果搬进媒体库。
 *
 * **为什么需要它**：媒体库是 App 自己爬 115 目录攒出来的本地索引，触发时机只有
 * 「手动点按」和「启动时的自动扫描」—— 服务器那边（刮削流水线）改完了，App 并不知道。
 * 所以服务器每轮刮削跑完会往 115 里写 `<信号目录>/<时间戳>.json`（默认 `/媒体库根/.pad_signal/`），
 * 这里负责把它读出来、变成"只扫这几个目录"的任务。
 *
 * 一轮做的事（每个环节都写在对应函数上）：
 *
 *  1. [SIGNAL_DIR_NAME] 目录列一次（**1 个请求**，没新文件就到此为止）；
 *  2. 读出新信号的 `dirs`/`gone`，按库根分组（不在任何库里的路径丢掉）；
 *  3. `dirs`：**先清这个目录的 nfo/海报缓存**，再排一条"只扫这些目录"的队列任务
 *     （[MediaScanner.enqueueTargeted]，Full + 不递归）；
 *  4. `gone`：按路径前缀把索引连扫描状态一起清掉（影片被移走/源目录被删，留着就是幽灵卡片）；
 *  5. 游标（处理到哪个文件）落盘，下次接着走 —— 离线期间攒下的信号不会丢。
 *
 * **清缓存这步是必须的**：115 上的 nfo/海报是**原地覆盖**写的（cd2 不留 `（1）` 副本），
 * pick_code 很可能没变，而 nfo 缓存的 key 是 `nfo|版本|pickCode|upt`、海报缓存按
 * `img_<pickCode>` 命名 —— 不清就永远命中旧内容，重扫了也看不见新简介/新海报。
 *
 * ★ 请求量：一轮正常同步就是"列信号目录 1 次 + 每个变动目录几次"，很小；**只有**积压太多时
 *   会退化成快速扫描，那一轮的量由库自己的限速（`MediaLibraryEntity.rateLimitMs`）决定 ——
 *   库没设限速时建议补一个（500~1000ms），或者直接开库里的**阶梯限速**（按目录数自动加长间隔，
 *   见 `MediaLibraryEntity.rateTiered`）—— 否则大库的一轮快速扫描会把 115 的访问上限打满。
 *
 * ★ 与**定时扫描**的互斥：两者可能同时触发（都在登录后跑起来），而它们要做的事重叠 ——
 *   定向任务拿的是服务器刚刮完的那批变动，再整库扫一遍纯属重复。规则是**忽略定时任务**：
 *   这边排下定向任务时记一笔 [targetedAt]（[hasRecentWork] 供启动块判断），
 *   并把已经排队的定时任务撤掉（[MediaScanner.dropAutoQueued]）。
 */
class PadSync(
    private val api: OpenApi,
    private val okHttpClient: OkHttpClient,
    private val dao: MediaDao,
    private val scanner: MediaScanner,
    private val prefs: MediaPrefs,
    private val mediaCache: MediaCache?,
    private val imageUrlResolver: ImageUrlResolver,
    private val imageCacheDir: File,
    private val scope: CoroutineScope,
) {
    companion object {
        private const val TAG = "PadSync"

        /** 服务器默认写的信号目录名（在媒体库根下面） */
        internal const val SIGNAL_DIR_NAME = ".pad_signal"

        /**
         * 找不到信号目录时的统一文案。
         *
         * 别只说"没找到"：这条路上用户唯一能做的是**手选信号目录**或者改库根，
         * 所以两个动作都要写出来（现场就是这么卡住的）。
         */
        private const val SIGNAL_DIR_MISSING =
            "没找到信号目录 $SIGNAL_DIR_NAME（库根及上一级都没有）—— 服务器写在别处就去设置里手选「信号目录」，" +
                "或者把媒体库根改到刮削输出的那一层"

        /** 一次列信号目录取多少条（服务器只留最近 50 个） */
        private const val SIGNAL_LIST_LIMIT = 100

        /**
         * 列**库内目录**时每页取多少条（与信号目录分开：信号目录只有几十个文件，库根下几百个目录）。
         *
         * 早先这里复用 [SIGNAL_LIST_LIMIT]（=100）且**不翻页**，于是"番号目录排在 100 名之后"
         * 就没法换到 cid —— 信号明明落在库内，界面报「在库内但没找到」。库根下 300+ 目录很常见
         * （见 85e7673 的实测），所以库内列举一律翻页。
         */
        private const val DIR_LIST_LIMIT = 200

        /** 单个目录最多翻多少页（200 × 20 = 4000 个子目录，再多就放弃，别打满 115 频控） */
        private const val DIR_LIST_MAX_PAGES = 20

        /**
         * 按目录名回落时，最多翻多少页（每页 [SIGNAL_LIST_LIMIT] 项）。
         *
         * 兜底本身是低频动作（只在信号路径认不出库根时发生），但一个库根下几百项很常见，
         * 全翻一遍会打满 115 的频控 —— 24 页 = 2400 项，够覆盖绝大多数库，再多就放弃回落。
         */
        private const val REMAP_MAX_PAGES = 24

        /** 一轮最多按信号定向扫几个目录；超了改成整库快速扫描（省请求也更稳） */
        private const val MAX_TARGETED_DIRS = 80

        /** 一轮最多吃几个积压信号；超了同上（离线好几天之后的补课） */
        private const val MAX_TARGETED_SIGNALS = 12

        /**
         * 同一个信号连续读不出来多少轮之后**跳过它**。
         *
         * 读失败基本都是瞬时的（115 频控、网络抖动），所以前几轮不推进游标、原地下次再试；
         * 但万一是文件真坏了，不能让后面所有信号永远堵着 —— 到次数就跳过并提示。
         */
        private const val MAX_READ_RETRIES = 5

        /**
         * "刚排过定向扫描"的**避让窗口**（见 [hasRecentWork]）。
         *
         * 取 30 分钟：定时扫描是**每次启动**判一次的，而这个窗口要能把"启动时两边撞上"和
         * "启动后登录流又发了一次 true（token 刷新）"这两种情况都盖住 ——
         * 前者的间隔是秒级，后者可能隔几分钟。再长就会把"用户隔了很久重启、该扫的定时任务"
         * 也一并吃掉，那就变成"自动扫描时灵时不灵"了。
         */
        private const val SUPPRESS_WINDOW_MS = 30 * 60_000L
    }

    /**
     * 本进程里**刚给哪个库排过定向扫描**（libraryId → 时刻）。
     *
     * 定时扫描（启动时那条）据此避让：两边同时触发时，定向任务拿的是服务器刚刮完的那批变动，
     * 这时再整库扫一遍纯属重复劳动，而 115 的频控额度是稀缺的。
     */
    private val targetedAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    /**
     * 这个库**刚刚**被流水线同步排过定向扫描吗（[SUPPRESS_WINDOW_MS] 之内）。
     *
     * 定时扫描启动前问这一句 —— 是的话这一轮就**忽略定时任务**（用户明确要求的规则）。
     * 反向也有一道：[MediaScanner.dropAutoQueued] 会把已经排队的定时任务撤掉，
     * 两边一起才能盖住"谁先谁后都行"。
     */
    fun hasRecentWork(libraryId: Long, now: Long = System.currentTimeMillis()): Boolean {
        val at = targetedAt[libraryId] ?: return false
        return now - at <= SUPPRESS_WINDOW_MS
    }

    private val mutex = Mutex()
    private var loop: Job? = null

    /** 这个进程里找过信号目录了吗 —— 找不到时不至于每轮都去列库根（手动同步会重置它） */
    private var discoverTried = false

    /** 连续"信号读不出来"的轮数（见 [MAX_READ_RETRIES]） */
    private var readFailures = 0

    /** 最近一次列目录失败的原因（限流/网络）—— 用来把状态行写实话，别把"列不动"说成"没新信号" */
    private var lastListError: String? = null

    /**
     * **这一轮**有没有请求失败过（限流/断网）。
     *
     * 与 [lastListError] 的区别：那个会被后面的成功调用清空，这里只在本轮开始时重置。
     * 用途见 [pollInner] 末尾：失败过的轮次**不能推进游标**，否则没换到 cid 的目录就悄悄丢了。
     */
    private var roundListError: String? = null

    /** 起常驻轮询（登录后调）。重复调只起一个；间隔每轮重读，改设置下一轮就生效 */
    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            while (true) {
                runCatching { poll(manual = false) }
                val minutes = runCatching { prefs.padPollMinutes.first() }.getOrDefault(10)
                delay(minutes.coerceIn(1, 24 * 60) * 60_000L)
            }
        }
    }

    fun stop() {
        loop?.cancel()
        loop = null
    }

    /** 设置页「立即同步」：忽略"找过没找到"的记忆，重找一次信号目录 */
    suspend fun syncNow(): PadSyncReport = poll(manual = true)

    private suspend fun poll(manual: Boolean): PadSyncReport {
        val report = try {
            mutex.withLock { pollInner(manual) }
        } catch (e: Exception) {
            Log.w(TAG, "同步失败: ${e.message}")
            PadSyncReport(note = "同步失败：${e.message ?: "未知错误"}")
        }
        runCatching { prefs.setPadLast(System.currentTimeMillis(), report.note) }
        if (report.signals > 0 || report.dirs > 0 || report.gone > 0 || manual) {
            Log.i(TAG, "同步：${report.note}")
        }
        return report
    }

    private suspend fun pollInner(manual: Boolean): PadSyncReport {
        if (!prefs.padSyncEnabled.first()) return PadSyncReport(note = "已关闭")
        if (manual) discoverTried = false
        roundListError = null

        val dir = signalDir() ?: return PadSyncReport(
            note = lastListError?.let { "列目录失败：$it" } ?: SIGNAL_DIR_MISSING,
        )
        val page = listFiles(dir.cid) ?: return PadSyncReport(note = "列信号目录失败：${lastListError ?: "网络异常"}")
        val files = page.items.filter { !it.isDir }
        val cursor = prefs.padCursor.first()
        val fresh = newSignalNames(cursor, files.map { it.fn })
        if (fresh.isEmpty()) return PadSyncReport(note = "无新信号")

        val byName = files.associateBy { it.fn }
        val signals = mutableListOf<PadSignal>()
        var broken = 0
        fresh.forEach { name ->
            val text = byName[name]?.let { readText(it.pc) }
            val parsed = text?.let { parseSignal(it) }
            if (parsed == null) broken++ else signals += parsed
        }

        val libraries = dao.libraries().first()
        val newest = fresh.last()
        val dirs = signals.flatMap { it.dirs }.map { it.trimEnd('/') }.filter { it.isNotEmpty() }.distinct()
        val gone = signals.flatMap { it.gone }.map { it.trimEnd('/') }.filter { it.isNotEmpty() }.distinct()

        // 读不出来（多半是 115 频控/网络抖动）：**不推进游标**，下一轮原样重试 ——
        // 把游标推过去就等于这批变动永远丢了（信号文件还在，重试是免费的）。
        // 只有连续多次都读不出来（文件真坏了）才跳过，免得后面的信号被永远堵着。
        if (broken > 0) {
            readFailures++
            if (readFailures < MAX_READ_RETRIES) {
                Log.w(TAG, "有 $broken 个信号读不出来（第 $readFailures 次），本轮不推进游标，下次重试")
                return PadSyncReport(signals = fresh.size, note = "有 $broken 个信号读不出来，稍后重试")
            }
            Log.w(TAG, "有 $broken 个信号连续 $readFailures 次读不出来，跳过它们")
            prefs.setPadCursor(newest)
            readFailures = 0
            return PadSyncReport(signals = fresh.size, note = "有 $broken 个信号读不出来，已跳过")
        }
        readFailures = 0

        // 信号本身没问题、只是积压太多（离线好几天）：别逐个目录追了，整库快速扫一遍更稳
        // （快速扫描省请求，且"没变的叶子目录"本来就会被剪掉）。
        // ★ 只扫**信号里那些目录所属的库**，不是所有库 —— 积压时按整账号的库全扫一遍，
        //   碰上大库（几百个演员目录）会瞬间打满 115 的访问上限（实测踩过，见 PAD_SIGNAL.md）。
        // ★ 归属必须**算上按目录名回落**：库根还是改结构之前那一层时，只按完整路径认库会得到
        //   0 个库，于是"改为这 0 个库快速扫描"——游标照推、一个库都没扫，整批变动就此丢掉。
        if (signals.size > MAX_TARGETED_SIGNALS || dirs.size > MAX_TARGETED_DIRS) {
            val outside = dirs.filter { libraryForPath(it, libraries) == null }
            val remapped = if (outside.isEmpty()) emptyMap() else remapOutsidePaths(outside, libraries)
            val owners = (
                dirs.mapNotNull { libraryForPath(it, libraries)?.library?.id } +
                    remapped.values.map { it.library.id }
                ).distinct()
            if (owners.isEmpty()) {
                prefs.setPadCursor(newest)
                return PadSyncReport(
                    signals = signals.size,
                    note = "积压 ${signals.size} 个信号/${dirs.size} 个目录，但一个都不在任何库内" +
                        " —— 媒体库的根路径多半还是刮削改结构之前的那一层，去媒体库里改一下",
                )
            }
            owners.mapNotNull { id -> libraries.firstOrNull { it.id == id } }
                .forEach { lib ->
                    scanner.enqueue(lib, ScanMode.Fast)
                    // 退化成整库扫描也是"流水线同步干了活"：同样让定时扫描避开这个库
                    targetedAt[lib.id] = System.currentTimeMillis()
                    scanner.dropAutoQueued(lib.id)
                }
            prefs.setPadCursor(newest)
            return PadSyncReport(
                signals = signals.size,
                note = "积压 ${signals.size} 个信号/${dirs.size} 个目录，改为这 ${owners.size} 个库快速扫描",
            )
        }

        // dirs 落到库：不在任何库根下的路径本来也不会入库，丢掉（日志里记个数）。
        val queued = queueDirs(dirs, libraries)
        // gone：同样按库的写法换算，才能删到历史行（换算不出来就按原样删）
        applyGone(gone, libraries)

        // ★ 这一轮有请求失败（限流/断网）、又有目录没换到 cid → **不推进游标**。
        //   推了就等于把它们悄悄丢掉：信号文件还在，但下一轮的水位线已经越过它，
        //   那部片再也不会被这条链路扫到（只能等下一次全量扫描）。重试是幂等的。
        val failed = roundListError
        if (failed != null && queued.unresolvedPaths.isNotEmpty()) {
            return PadSyncReport(
                signals = signals.size,
                dirs = queued.resolved,
                note = "同步 ${signals.size} 个信号，排了 ${queued.resolved} 个目录；" +
                    "${queued.unresolvedPaths.size} 个目录没换到 cid（$failed）—— 本轮不推进游标，稍后重试",
            )
        }
        prefs.setPadCursor(newest)

        val note = buildString {
            append("同步 ${signals.size} 个信号")
            if (queued.resolved > 0) append("，排了 ${queued.resolved} 个目录（${queued.libraries} 个库）")
            if (gone.isNotEmpty()) append("，清掉 ${gone.size} 个已移走目录")
            if (queued.outside > 0) {
                // 已经排进去几个时，剩下的库外路径多半是原始下载目录/子目录 —— 别写成"同步没成"
                append(
                    if (queued.resolved > 0) "，另有 ${queued.outside} 个在库外（已忽略）"
                    else "，${queued.outside} 个目录不在任何库内",
                )
            }
            append(queued.problemDetail())
        }
        return PadSyncReport(signals = signals.size, dirs = queued.resolved, gone = gone.size, note = note)
    }

    // ---- 手动同步：指定一份信号文件，先跟库比对再排 ----

    /**
     * 列信号目录里的信号文件（新的在前），供设置页「手动同步文件」挑一份。
     *
     * 与自动轮询共用信号目录的查找（[signalDir]）；手动操作会**重置"找过没找到"的记忆**，
     * 让用户刚把信号目录挪到别处时不必重启 App。
     */
    suspend fun listSignalFiles(): SignalFileList = mutex.withLock {
        discoverTried = false
        val dir = signalDir() ?: return@withLock SignalFileList(
            emptyList(),
            lastListError?.let { "列目录失败：$it" } ?: SIGNAL_DIR_MISSING,
        )
        val page = listFiles(dir.cid)
            ?: return@withLock SignalFileList(emptyList(), "列信号目录失败：${lastListError ?: "网络异常"}")
        val files = page.items
            .filter { !it.isDir && it.fn.endsWith(".json") }
            .mapNotNull { item -> item.pc?.takeIf { it.isNotEmpty() }?.let { SignalFileChoice(item.fn, it) } }
            .sortedByDescending { it.name }
        SignalFileList(files, null)
    }

    /**
     * 读一份信号并跟**本地库**比对：每个目录在不在库里、库里已经有几部。
     *
     * 这一步只查本地索引（零接口请求，读文件本身那是 1~2 次），所以可以放心在对话框里跑。
     * 返回 null = 读不到/格式不对/找不到信号目录，界面据此提示。
     */
    suspend fun inspectSignal(name: String): SignalInspection? = mutex.withLock {
        discoverTried = false
        val dir = signalDir() ?: return@withLock null
        val page = listFiles(dir.cid) ?: return@withLock null
        val file = page.items.firstOrNull { !it.isDir && it.fn == name } ?: return@withLock null
        val text = readText(file.pc) ?: return@withLock null
        val signal = parseSignal(text) ?: return@withLock null
        val libraries = dao.libraries().first()
        val dirs = signal.dirs.map { it.trimEnd('/') }.filter { it.isNotEmpty() }.distinct()
        val statuses = dirs.map { raw ->
            val match = libraryForPath(raw, libraries)
            SignalDirStatus(
                raw = raw,
                path = match?.path ?: raw,
                libraryName = match?.library?.name.orEmpty(),
                existing = match?.let { runCatching { dao.movieCountIn(it.path) }.getOrDefault(0) } ?: 0,
            )
        }
        SignalInspection(
            name = name,
            dirs = statuses,
            hint = rootLiftHint(statuses.filter { !it.inLibrary }.map { it.raw }, libraries),
        )
    }

    /**
     * 手动排一份信号文件（**不看游标、也不推进它**）。
     *
     * 自动轮询失败时的兜底：用户明确挑了这份文件，就按它 [SignalInspection] 里的目录排队列。
     * [onlyPaths] 非空 = 只排这些（对话框里「同步未同步的 N 个」传的就是 pending 那批）；
     * 空/null = 全部目录都排（「全部重新同步」）。
     *
     * ★ **不推进游标**：手动只处理这一份，跳过中间那些信号就等于把它们永远丢了
     *   （游标是"处理到哪儿"的水位线，只有顺序消费它的自动轮询才有资格推）。
     *   代价是下次自动轮询会把这批目录**再**排一遍 —— 定向扫描是幂等的，多扫一次只是多几次请求。
     * ★ **不动 `gone`**：用户可能挑的是一份**旧**信号，而它的 `gone` 说的是"当时那个目录没了" ——
     *   后来重新刮好、新信号里又在 `dirs` 里出现过的目录，拿旧 gone 去删就是把好的索引删掉。
     *   gone 的语义依赖"按时间顺序消费"，只有自动轮询那条路成立，所以这里一律跳过：
     *   游标没动，下一轮自动同步会按顺序把 gone 处理掉，不漏。
     * ★ 不看 [prefs.padSyncEnabled]：关掉自动同步的人正是最需要手动的（他不想后台轮询，
     *   但想按需搬一次）。
     */
    suspend fun applySignal(name: String, onlyPaths: List<String>? = null): PadSyncReport {
        val report = try {
            mutex.withLock { applySignalInner(name, onlyPaths) }
        } catch (e: Exception) {
            Log.w(TAG, "手动同步失败: ${e.message}")
            PadSyncReport(note = "手动同步失败：${e.message ?: "未知错误"}")
        }
        runCatching { prefs.setPadLast(System.currentTimeMillis(), report.note) }
        Log.i(TAG, "手动同步「$name」：${report.note}")
        return report
    }

    private suspend fun applySignalInner(name: String, onlyPaths: List<String>?): PadSyncReport {
        discoverTried = false
        val dir = signalDir() ?: return PadSyncReport(note = SIGNAL_DIR_MISSING)
        val page = listFiles(dir.cid)
            ?: return PadSyncReport(note = "列信号目录失败：${lastListError ?: "网络异常"}")
        val file = page.items.firstOrNull { !it.isDir && it.fn == name }
            ?: return PadSyncReport(note = "信号目录里没有 $name")
        val text = readText(file.pc) ?: return PadSyncReport(signals = 1, note = "$name 读不出来，稍后再试")
        val signal = parseSignal(text) ?: return PadSyncReport(signals = 1, note = "$name 不是有效的信号文件")

        val libraries = dao.libraries().first()
        val all = signal.dirs.map { it.trimEnd('/') }.filter { it.isNotEmpty() }.distinct()
        // ★ 挑选按**归一化后**比较（去掉前导/尾随斜杠）：库里路径的写法不统一
        //（`/媒体库根/x` 与 `媒体库根/x` 都可能），而 onlyPaths 的调用方传的是
        // 信号里的原始写法、也可能传换算成库写法的那个 —— 只按字符串比会静默挑不中
        //（对话框显示"未同步 3 个"、点下去却提示"没有要同步的目录"）。
        val wanted = if (onlyPaths.isNullOrEmpty()) {
            all
        } else {
            val want = onlyPaths.map { normSignalPath(it) }.toSet()
            all.filter { normSignalPath(it) in want }
        }
        if (wanted.isEmpty()) return PadSyncReport(signals = 1, note = "这份信号里没有要同步的目录")

        val queued = queueDirs(wanted, libraries)
        // gone 不在这里处理（见 applySignal 的说明）：旧信号里的 gone 可能指向后来重新刮好的目录
        val gone = signal.gone.map { it.trimEnd('/') }.filter { it.isNotEmpty() }.distinct()

        val note = buildString {
            append("手动同步 $name")
            if (queued.resolved > 0) append("：排了 ${queued.resolved} 个目录（${queued.libraries} 个库）")
            else append("：没排出目录")
            if (gone.isNotEmpty()) append("，${gone.size} 个已移走目录留给自动同步清理")
            if (queued.outside > 0) {
                // 已经排进去几个时，剩下的库外路径多半是原始下载目录/子目录 —— 别写成"同步没成"
                append(
                    if (queued.resolved > 0) "，另有 ${queued.outside} 个在库外（已忽略）"
                    else "，${queued.outside} 个目录不在任何库内",
                )
            }
            append(queued.problemDetail())
        }
        return PadSyncReport(signals = 1, dirs = queued.resolved, gone = 0, note = note)
    }

    /**
     * [queueDirs] 的结果：排进了几个目录、涉及几个库、几个路径不属于任何库。
     *
     * 除了计数还带**具体路径**：刮削规则一改（比如 MDCx 去掉演员那一层、`/演员/番号` → `/番号`），
     * 信号里的目录就可能和库根对不上，或者路径段在 115 上已经改了名 —— 这两种情况早先都只
     * 打一行日志、界面上只剩一句"没排出目录"，用户完全无从下手。带上路径，同步结果里直接
     * 能看出是哪一层断的。
     */
    private data class DirsQueued(
        val resolved: Int,
        val libraries: Int,
        val outside: Int,
        /** 这一轮一共要排多少个目录（用来判断"全军覆没"） */
        val total: Int = 0,
        /** 落在所有库根之外（库根被改过 / 信号结构与库根不匹配） */
        val outsidePaths: List<String> = emptyList(),
        /** 在库内、但沿路径找不到这一层目录（被改名 / 移走 / 分页里没列到） */
        val unresolvedPaths: List<String> = emptyList(),
        /** 库根比这批目录深时的具体建议（见 [rootLiftHint]） */
        val hint: String? = null,
    )

    /**
     * 出问题时的路径明细（一切正常返回空串，不占地方）。
     *
     * 这是"改了刮削规则之后流水线同步不生效"唯一的现场：信号里的目录落在库根之外、
     * 或者某一层在 115 上已经改了名。早先界面只有一句"没排出目录"，看不出是哪一层断的。
     */
    private fun DirsQueued.problemDetail(): String = buildString {
        val concrete = hint
        if (concrete != null) {
            // 能算出"改到哪一层"就直接说，比让用户自己对照两边路径强
            append("\n$concrete")
        } else if (total > 0 && outsidePaths.size == total) {
            append("\n所有目录都不在库内 —— 媒体库的根路径多半还是刮削改结构之前的那一层，去媒体库里改一下")
        }
        if (outsidePaths.isNotEmpty() && resolved == 0) {
            // 一条都没排进去才值得逐个列出来；已经排进去几个时，剩下的多半是原始下载目录/子目录，
            // 列出来只会让人以为同步坏了（摘要行里已经给了个数）
            append("\n【不在库内】\n· ")
            append(outsidePaths.take(3).joinToString("\n· "))
            if (outsidePaths.size > 3) append("\n· …另有 ${outsidePaths.size - 3} 个")
        }
        if (unresolvedPaths.isNotEmpty()) {
            append("\n【在库内但没找到】\n· ")
            append(unresolvedPaths.take(3).joinToString("\n· "))
            if (unresolvedPaths.size > 3) append("\n· …另有 ${unresolvedPaths.size - 3} 个")
        }
    }

    /**
     * 把这些目录落到扫描队列（自动轮询与手动同步共用）。
     *
     * 落库时**同时把路径改写成该库的写法**（见 [libraryForPath]），后面查 cid、写 dirPath 都用它。
     * 先失效缓存再入队：扫描是队列串行执行的，等它开跑时缓存已经被清掉了。
     * 排下定向任务时顺手记"这个库刚被关照过"（定时扫描据此避让）并撤掉已排队的定时任务。
     */
    private suspend fun queueDirs(
        dirs: List<String>,
        libraries: List<MediaLibraryEntity>,
    ): DirsQueued {
        // ① 先按完整路径认库
        val directMatches = dirs.mapNotNull { p -> libraryForPath(p, libraries)?.let { p to it } }
        val directPaths = directMatches.map { it.first }.toSet()
        val unmatched = dirs.filter { it !in directPaths }
        // ② 认不出的再按**目录名**回落一次（刮削工具改了结构、信号还按旧根写的时候靠它）
        val remapped = if (unmatched.isNotEmpty()) remapOutsidePaths(unmatched, libraries) else emptyMap()
        val resolvedByPath: Map<String, PathMatch> = buildMap {
            directMatches.forEach { (p, m) -> put(p, m) }
            remapped.forEach { (p, m) -> put(p, m) }
        }
        val outsidePaths = dirs.filter { it !in resolvedByPath }
        val grouped = resolvedByPath.values.groupBy { it.library.id }
        var queued = 0
        var resolvedCount = 0
        val unresolvedPaths = ArrayList<String>()
        // 同一轮里多条路径常常共享上级目录（片目录 + 它的子目录）：列一次就够。
        // 尤其重要 —— 库根下有几百个目录时要翻好几页，每条路径各翻一遍就是白花请求。
        val dirCache = HashMap<String, List<Pair<String, String>>>()
        grouped.forEach { (libId, matches) ->
            val library = libraries.firstOrNull { it.id == libId } ?: return@forEach
            val unique = matches.distinctBy { it.path }
            val resolved = unique.mapNotNull { m ->
                // 回落那条路已经把 cid 攥在手里了（逐级下钻来的），没必要时再列一遍
                (m.cid ?: resolveDirCid(library, m.path, dirCache))?.let { it to m.path }
            }
            resolvedCount += resolved.size
            // 在库内却没解析出 cid：目录被改名 / 移走 / 列目录分页里没翻到 —— 也要能看见
            unresolvedPaths += unique.map { it.path }.filter { p -> resolved.none { it.second == p } }
            if (resolved.isNotEmpty()) {
                resolved.forEach { (_, p) -> dropCaches(p) }
                scanner.enqueueTargeted(library, resolved)
                targetedAt[library.id] = System.currentTimeMillis()
                scanner.dropAutoQueued(library.id)
                queued++
            } else {
                Log.i(TAG, "「${library.name}」这几个目录没解析出 cid（跳过）：${unique.map { it.path }}")
            }
        }
        return DirsQueued(
            resolved = resolvedCount,
            libraries = queued,
            outside = outsidePaths.size,
            total = dirs.size,
            outsidePaths = outsidePaths,
            unresolvedPaths = unresolvedPaths,
            // 只有在**一个都没排进队列**时才建议动库根：能按目录名回落成功，说明库根是对的
            //（信号里的原始下载目录本来就在库外），这时候让用户改库根反而把结构搞歪
            hint = if (resolvedCount == 0) rootLiftHint(outsidePaths, libraries) else null,
        )
    }

    /**
     * 信号里的路径落在所有库根之外时，按**目录名**回落一次。
     *
     * 典型场景（用户报的）：MDCx 改了刮削规则，实际输出到
     * `下载根/刮削输出/<番号 演员名>`，但信号里写的是 `/下载根/<番号>` —— 中间少了一层。
     * 让用户去改库根等于跟着刮削工具的结构走，不如按目录名认一次。
     *
     * 做法：先找出"库根的**父目录**正好是这条路径的祖先"的那个库（信号 `/下载根/…` ↔
     * 库根 `下载根/刮削输出`），然后从库根开始**逐级下钻**，每一段都要求唯一命中。
     *
     * 逐级下钻（而不是"匹配一段、剩下原样拼"）是为了**新旧两种布局都成立**：
     * - 新扁平：`/下载根/abc-123` → `刮削输出/abc-123 示例演员`
     * - 旧演员层：`/下载根/示例演员二/abc-123` → `刮削输出/示例演员二/abc-123 示例演员二`
     *   旧布局的第二段同样可能带演员后缀，原样拼会得到不存在的路径。
     *
     * 任何一段没命中或多义命中都放弃这条路径（原样留在 outside 里，不猜）。
     * 页数有预算 [REMAP_MAX_PAGES]，别把 115 频控打满。
     */
    private suspend fun remapOutsidePaths(
        paths: List<String>,
        libraries: List<MediaLibraryEntity>,
    ): Map<String, PathMatch> {
        if (paths.isEmpty()) return emptyMap()
        // 页数预算**跨路径共享**：兜底本身是低频动作，但一个库根下几百项时全翻一遍会打满频控
        val budget = intArrayOf(REMAP_MAX_PAGES)
        // cid → 该目录下的 (子目录名, cid)。多条路径常常共享目录（同一部片的主目录 + 它的子目录），
        // 缓存一次就不必为每条路径重新列一遍。
        val dirCache = HashMap<String, List<Pair<String, String>>>()

        val out = HashMap<String, PathMatch>()
        for (p in paths) {
            // 候选库根：库根的**父目录**正好是这条路径的祖先
            // （信号 `/下载根/...` ↔ 库根 `下载根/刮削输出` 就是这样对上的）
            var done = false
            for (lib in libraries) {
                if (done) break
                lib.rootCids.zip(lib.rootPaths).forEach { (rootCid, rawRoot) ->
                    if (done) return@forEach
                    val rootPath = rawRoot.trimEnd('/')
                    // 相对段：`/下载根/abc-123` + 库根父 `下载根` → [abc-123]
                    // （归一化写在 [relativeSegments] 里，那个有单测 —— 前导斜杠不一致是这里最容易踩的坑）
                    val rel = relativeSegments(p, rootPath.substringBeforeLast('/', ""))
                        ?: return@forEach

                    // ★ 从库根开始**逐级下钻**，每一段都做"唯一名匹配"：新旧两种布局走的是同一条路。
                    //   新（扁平）：[abc-123]                → 刮削输出/abc-123 示例演员
                    //   旧（演员层）：[示例演员二, abc-123]  → 刮削输出/示例演员二/abc-123 示例演员二
                    //   旧布局的第二段同样带演员后缀，所以**不能**把剩余段原样拼上去（那会拼出
                    //   `.../示例演员二/abc-123` 这种不存在的路径），必须每一级都往下认一次。
                    var cid = rootCid
                    var acc = rootPath
                    var ok = true
                    for (seg in rel) {
                        if (seg.length < 2) { ok = false; break }
                        val dirs = childDirs(cid, dirCache, budget)
                        if (dirs == null) { ok = false; break }
                        val hits = dirs.filter { (name, _) -> padLeafMatches(name, seg) }
                        if (hits.size != 1) { ok = false; break } // 没命中或多义都不猜
                        acc = "$acc/${hits[0].first}"
                        cid = hits[0].second
                    }
                    if (ok) {
                        // cid 一并带出去：入队时不必从库根再列一遍（那一遍可能翻不到这一项）
                        out[p] = PathMatch(lib, acc, cid)
                        Log.i(TAG, "信号路径 $p 不在库内，按目录名补到 $acc")
                        done = true
                    }
                }
            }
        }
        return out
    }

    /** gone：按库的写法换算后清索引（换算不出来就按原样清）。[deleteGone] 里连带清缓存与索引 */
    private suspend fun applyGone(gone: List<String>, libraries: List<MediaLibraryEntity>) {
        gone.forEach { raw -> deleteGone(libraryForPath(raw, libraries)?.path ?: raw) }
    }

    // ---- 信号目录：先用手里的 cid，没有就自己找（媒体库根下面的 .pad_signal）----

    private data class DirRef(val cid: String, val name: String)

    private suspend fun signalDir(): DirRef? {
        val saved = prefs.padSignalCid.first()
        val savedName = prefs.padSignalName.first()
        var cached: DirRef? = null
        if (saved.isNotEmpty()) {
            // ★ 缓存的 cid **必须先验一次**：刮削规则一改（比如 MDCx 去掉演员那一层，
            //   `/演员/番号` → `/番号`），`.pad_signal` 往往跟着重建／搬到新位置，cid 就换了；
            //   早先这里直接返回旧 cid，于是列目录一直失败、同步一直"没信号"，界面上只表现为
            //   "流水线不动了"，而缓存永远不会自愈（要用户手动清数据才知道）。
            //   列得出来就照用；列不出来（目录没了/挪走）就丢掉缓存、重新在库根下找一遍。
            val probe = listFiles(saved)
            if (probe != null) return DirRef(saved, savedName)
            // ★ 列不出来有两种原因：目录真没了/搬了，或者**只是这一次被限流**。
            //   早先一律当成"失效"把缓存删掉 —— 实测一次 429 就清掉了一个好好的 cid，
            //   之后库根下又找不到（信号目录在库根上一级），同步停了 8 小时。
            //   现在先留着当兜底，让下面的查找去纠正它；找到了会覆盖。
            cached = DirRef(saved, savedName)
            discoverTried = false
        }
        if (discoverTried) return cached
        discoverTried = true

        // 自己找，两步：
        // ① 库根下（每个库根一次列目录）
        // ② 库根的**上一级** —— 流水线把信号写在它自己的输出根下，而那个根可能比库根高一层。
        //    现场：库根 `下载根/刮削输出`，MDCx 改了新建规则后输出上提到 `下载根`，
        //    `.pad_signal` 也跟着到了上一级。只往下找就永远找不到，界面上只剩"同步不了了"。
        //    上一级的 cid 从列目录返回的祖先链里拿（`data.path` 倒数第二项），不额外花请求。
        // 找的顺序：先库根本身，**紧接着**它的上一级；找到就返回。
        // 每探一个父目录都先去重（多个库常常共用一个父），常见情况只多花 1 次请求。
        val parents = HashSet<String>()
        val libs = dao.libraries().first()
        scanning@ for (lib in libs) {
            for ((cid, _) in lib.rootCids.zip(lib.rootPaths)) {
                val page = listFiles(cid)
                if (page == null) {
                    // 已经被限流 / 断网：继续列只会把额度打得更空，这一轮到此为止
                    if (lastListError != null) break@scanning
                    continue
                }
                val hit = page.items.firstOrNull { it.isDir && it.fn == SIGNAL_DIR_NAME }
                if (hit != null) {
                    val found = DirRef(hit.fid ?: continue, hit.fn)
                    Log.i(TAG, "找到信号目录「${found.name}」cid=${found.cid}")
                    prefs.setPadSignalDir(found.cid, found.name)
                    return found
                }
                val up = parentOfChain(page.path, cid) ?: continue
                val upCid = up.cid
                if (upCid.isNullOrEmpty() || !parents.add(upCid)) continue
                val upHit = listFiles(upCid)?.items?.firstOrNull { it.isDir && it.fn == SIGNAL_DIR_NAME }
                    ?: continue
                val found = DirRef(upHit.fid ?: continue, "${up.name}/$SIGNAL_DIR_NAME")
                Log.i(TAG, "信号目录在库根之外（上一级）：「${found.name}」cid=${found.cid}")
                prefs.setPadSignalDir(found.cid, found.name)
                return found
            }
        }
        // 查找过程中有请求失败（限流/网络）→ 这一轮不算"找过了"，下一轮接着找；
        // 全部列成功、确实没有 .pad_signal 才锁住（否则每轮白列 9 个库根）
        if (lastListError != null) discoverTried = false
        Log.i(TAG, "没找到信号目录 $SIGNAL_DIR_NAME（库根及其上一级都没有）")
        return cached
    }

    private suspend fun listFiles(cid: String, limit: Int = SIGNAL_LIST_LIMIT) =
        runCatching { parseFilesResponse(api.files(cid = cid, limit = limit)) }
            .onSuccess { lastListError = null }
            .onFailure {
                lastListError = it.message ?: it::class.java.simpleName
                roundListError = roundListError ?: lastListError
                Log.w(TAG, "列目录失败 cid=$cid: ${it.message}")
            }
            .getOrNull()

    /**
     * 列一个目录下的**全部**子目录（翻页），返回 (目录名, cid)。
     *
     * 两条路共用：[resolveDirCid] 逐段下钻换 cid、[remapOutsidePaths] 按目录名认片。
     * 早先两处各自只取首页（100 项）：库根下三百多个番号目录时，排在后面的目录换不到 cid，
     * 信号明明落在库内，界面却报「在库内但没找到」。
     *
     * @param budget 非空 = 跨调用共享的页数预算（回落那条路用，见 [REMAP_MAX_PAGES]）；用完即返回 null
     */
    private suspend fun childDirs(
        cid: String,
        cache: MutableMap<String, List<Pair<String, String>>>,
        budget: IntArray? = null,
    ): List<Pair<String, String>>? {
        cache[cid]?.let { return it }
        var pages = 0
        fun takePage(): Boolean {
            if (budget != null && budget[0] <= 0) return false
            if (pages >= DIR_LIST_MAX_PAGES) return false
            pages++
            if (budget != null) budget[0]--
            return true
        }
        if (!takePage()) return null
        val first = listFiles(cid, DIR_LIST_LIMIT) ?: return null
        val all = first.items.toMutableList()
        while (all.size < first.count && takePage()) {
            val page = runCatching {
                parseFilesResponse(api.files(cid = cid, limit = DIR_LIST_LIMIT, offset = all.size))
            }.getOrNull() ?: break
            if (page.items.isEmpty()) break
            all += page.items
        }
        val dirs = all.filter { it.isDir && it.fn.isNotBlank() }
            .mapNotNull { f -> f.fid?.let { fid -> f.fn to fid } }
        cache[cid] = dirs
        return dirs
    }

    /**
     * 读信号文件正文：115 要先用 pick_code 换直链再 GET。
     *
     * 失败的常见成因是 115 的频控 —— 返回 null 让上层走"整库快速扫描"兜底，不在这里重试。
     */
    private suspend fun readText(pickCode: String?): String? {
        if (pickCode.isNullOrEmpty()) {
            Log.w(TAG, "信号文件没有 pick_code，读不了")
            return null
        }
        return runCatching {
            val env = api.downUrl(pickCode)
            val data = env.envData()
            if (data == null) {
                // 频控/失效在这一步就出结果：115 回的是 state=false + error 文案
                Log.w(TAG, "信号 downurl 没给 data：${env.envMsg() ?: env.toString().take(120)}")
                return null
            }
            // data 的 key 不一定是 pickCode（可能换成 fid），条目里自带 pick_code；url 有时是对象、有时是字符串
            val entry = data.values.firstOrNull() as? JsonObject
            val url = when (val el = entry?.get("url")) {
                is JsonObject -> (el.values.firstOrNull() as? JsonPrimitive)?.content
                is JsonPrimitive -> el.content
                else -> null
            }
            if (url.isNullOrEmpty()) {
                Log.w(TAG, "信号 downurl 里没有 url：${entry?.toString()?.take(120)}")
                return null
            }
            withContext(Dispatchers.IO) {
                okHttpClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "信号下载 HTTP ${resp.code}")
                        return@withContext null
                    }
                    resp.body?.string()
                }
            }
        }.onFailure {
            // 带上异常类型：115 这边的异常常带 null message，光打 message 查不出是谁
            Log.w(TAG, "读信号文件异常 ${it::class.java.simpleName}: ${it.message}")
        }.getOrNull()
    }

    // ---- 路径 → cid → 扫描任务 ----

    /**
     * 115 路径换 cid：
     *  ① 扫过的目录：`scan_state` 里按路径直接反查（零请求）；
     *  ② 其它目录（新片、新演员目录，甚至**整个库还没扫过**）：选一个"手里已经有 cid"的起点，
     *     再从那儿一层层列下去 —— 起点优先取路径下最深的、`scan_state` 里有的祖先；
     *     一个都没有就退回**库根本身**（它的 cid 是库设置里现成的，不需要任何请求换来）。
     */
    private suspend fun resolveDirCid(
        library: MediaLibraryEntity,
        path: String,
        dirCache: MutableMap<String, List<Pair<String, String>>> = HashMap(),
    ): String? {
        dao.scanStateKeyByPath(path)?.let { return it }
        val rootPair = library.rootCids.zip(library.rootPaths)
            .filter { (_, rp) -> path == rp.trimEnd('/') || path.startsWith(rp.trimEnd('/') + "/") }
            .maxByOrNull { (_, rp) -> rp.length }
            ?: return null
        val rootPath = rootPair.second.trimEnd('/')
        val hit = ancestorPaths(path, rootPath).firstNotNullOfOrNull { anc ->
            dao.scanStateKeyByPath(anc)?.let { anc to it }
        }
        val basePath = hit?.first ?: rootPath
        var cid = hit?.second ?: rootPair.first
        val rest = path.removePrefix(basePath).trimStart('/').split('/').filter { it.isNotEmpty() }
        for (seg in rest) {
            // ★ 必须**翻页列全**：库根下几百个番号目录时，只取首页会漏掉排在后面的那一个
            //   —— 明明在库内，这里返回 null，界面就报「在库内但没找到」
            cid = childDirs(cid, dirCache)?.firstOrNull { it.first == seg }?.second ?: return null
        }
        return cid
    }

    /**
     * 清这个目录下面条目的 nfo/海报缓存（**按 pick_code 精确清**，不能用粗前缀，
     * 那会把别的库的缓存一起清掉）。理由见 [PadSync] 的类注释。
     */
    private suspend fun dropCaches(path: String) {
        val codes = runCatching { dao.pickCodesInPath(path) }.getOrDefault(emptyList())
        if (codes.isEmpty()) return
        mediaCache?.invalidateAll(
            codes.mapNotNull { it.nfoPickCode }.distinct().map { MediaScanner.nfoCachePrefix(it) },
        )
        imageUrlResolver.evictPosterCache(
            codes.flatMap { listOfNotNull(it.posterPickCode, it.fanartPickCode, it.thumbPickCode) }.distinct(),
            imageCacheDir,
        )
    }

    /** 云端已经没有的目录：缓存清掉 + 索引连扫描状态一起删（[MediaDao.deleteLibraryContent] 就是按路径前缀做的） */
    private suspend fun deleteGone(path: String) {
        dropCaches(path)
        dao.deleteLibraryContent(path)
        Log.i(TAG, "清理已移走的目录：$path")
    }
}

/**
 * 信号里的目录名 vs 库里的目录名（`abc-123` ↔ `abc-123 示例演员`）。
 *
 * 只认"番号 + 分隔符 + 其它"三种真实布局：
 * - 同名：`abc-123` = `abc-123`
 * - 番号 + 演员：`abc-123 示例演员`、`ABC-301_某某`
 * - 番号 + 版本后缀：`ABC-301-C`、`ABC-301.4K`
 *
 * **不能用裸 startsWith**：`ABC-30` 会命中 `ABC-301`，信号里那一部就会被挂到别人家的目录上
 * —— 同步显示成功，片却是错的。所以要求紧跟着的字符必须是分隔符。
 */
internal fun padLeafMatches(dirName: String, leaf: String): Boolean {
    if (dirName.equals(leaf, ignoreCase = true)) return true
    if (!dirName.startsWith(leaf, ignoreCase = true)) return false
    if (dirName.length <= leaf.length) return false
    return dirName[leaf.length] in charArrayOf(' ', '-', '_', '.')
}

/**
 * 信号路径相对"库根父目录"的段（前后斜杠都归一化）。
 *
 * 两个来源的写法**从来不统一**：服务器写信号永远是 `/下载根/...`（带前导斜杠），
 * 而库里存的库根可能是 `下载根/刮削输出`（不带）—— 不归一化就 `removePrefix("下载根/")`
 * 匹配不上，段变成 `[下载根, abc-123]`，从库根下钻第一步就失败，整批回落白做。
 * （`libraryForPath` 早就为同一个坑做过归一化，这里是第二处。）
 *
 * @return 匹配不上返回 null；匹配上返回去掉空段后的相对路径段
 */
internal fun relativeSegments(signalPath: String, rootParent: String): List<String>? {
    val bare = signalPath.trim().trim('/')
    val parent = rootParent.trim().trim('/')
    if (parent.isEmpty() || bare.isEmpty()) return null
    if (!bare.startsWith("$parent/")) return null
    val rest = bare.removePrefix("$parent/")
    return rest.split('/').filter { it.isNotBlank() }.ifEmpty { null }
}
