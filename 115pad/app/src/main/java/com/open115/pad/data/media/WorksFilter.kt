package com.open115.pad.data.media

/**
 * 作品列表的筛选条件（多选；全空 = 不筛）。
 *
 * 各维度的**选项**都从"当前页面已经拿到的那批作品"里现算（见 [facetsOf]）——
 * 只列这个页面里真的有的年份/类型/标签，勾了必有结果，也不会出现空选项。
 *
 * **维度之间**的组合关系由 [mode] 决定（默认"与"）：与 = 每个勾了的维度都命中，
 * 或 = 任一维度命中，非 = 每个勾了的维度都不命中（即排除这些条件）。
 * **同一维度内**始终是"或"（2024 或 2023 都算命中）—— 同维度改成"与"的话，
 * 勾两个年份/两个互斥标签就永远没结果，那不是用户想要的"与"。
 */
data class WorksFilter(
    val years: Set<Int> = emptySet(),
    /**
     * 类型 / 标签 —— **合成一个维度**。
     *
     * 为什么不分两份：nfo 里 `<genre>` 与 `<tag>` 常常是同一批词（实测某库两边完全一样），
     * 分成两个维度要么列两遍一样的选项、要么其中一个永远空着。
     * 命中判据是"类型里有 **或** 标签里有"（[genreListOf] + `movie_tags`）。
     */
    val kinds: Set<String> = emptySet(),
    /** 演员（多选）：命中判据是"这部片有其中任意一位" */
    val actors: Set<String> = emptySet(),
    /** 多个维度之间怎么组合；默认 [FilterMode.AND] 与原先行为一致 */
    val mode: FilterMode = FilterMode.AND,
) {
    val isEmpty: Boolean get() = years.isEmpty() && kinds.isEmpty() && actors.isEmpty()

    /** 一共勾了几项（表头那个按钮上显示角标） */
    val selectedCount: Int get() = years.size + kinds.size + actors.size

    /**
     * 这部作品命中吗。
     *
     * ★ [extra] 是**单独查出来**的（标签与演员都在关联表里，`MovieCard` 上没有）——
     *   调用方一次查完整批、按 mediaKey 建好映射再传进来（见 [cardFacetsOf]），别在判断里现查。
     */
    fun matches(card: MovieCard, extra: CardFacets): Boolean {
        // 一个勾了的维度算一个条件；同一维度内仍是"命中任一"（见类注释）。
        // 先收集再按 mode 归约：三种模式共用同一套条件，避免"非"模式在半路 return false。
        val conditions = ArrayList<Boolean>(3)
        if (years.isNotEmpty()) conditions.add(card.year != null && card.year in years)
        if (kinds.isNotEmpty()) {
            conditions.add(
                genreListOf(card.genre).any { it in kinds } || extra.tags.any { it in kinds }
            )
        }
        if (actors.isNotEmpty()) conditions.add(extra.actors.any { it in actors })
        if (conditions.isEmpty()) return true
        return when (mode) {
            FilterMode.AND -> conditions.all { it }
            FilterMode.OR -> conditions.any { it }
            FilterMode.NOT -> conditions.none { it }
        }
    }
}

/**
 * 多个筛选维度之间的组合关系。
 *
 * 只控制"勾了多个维度"时的归约方式；单个维度内多选永远是"或"。
 */
enum class FilterMode {
    /** 每个勾了的维度都要命中（默认）：2024 **且** 类型含科幻 */
    AND,

    /** 任一勾了的维度命中即可：2024 **或** 类型含科幻 */
    OR,

    /** 每个勾了的维度都不命中：既不是 2024，也不含科幻（排除） */
    NOT,
}

/**
 * 一张卡片上**查不到**的那些维度：标签与演员都在关联表（`movie_tags` / `movie_actors`）里。
 *
 * 打包成一个对象而不是给 [WorksFilter.matches] 加两个 Set 参数：维度以后还会多，
 * 而调用方永远是"按 mediaKey 取一份"——多一个维度只改这里和构造的地方。
 */
data class CardFacets(
    val tags: Set<String> = emptySet(),
    val actors: Set<String> = emptySet(),
) {
    companion object {
        val Empty = CardFacets()
    }
}

/**
 * 一次查回这批作品的标签与演员，按 mediaKey 建好映射（筛选用）。
 *
 * 两条查询而不是每部片两条：列表最多几百条，逐条查就是上千次查询。
 * 但 `IN (:keys)` 会被 Room 展开成 N 个占位符，SQLite 有变量数上限（老内核 999），
 * 大库（几千部）一把梭会抛异常 —— 所以按 [KEY_CHUNK] 分块查、逐块合并。
 */
private const val KEY_CHUNK = 500

suspend fun cardFacetsOf(dao: MediaDao, keys: List<String>): Map<String, CardFacets> {
    if (keys.isEmpty()) return emptyMap()
    // ★ 用可变集合**单次累加**，不要 `old.copy(tags = old.tags + name)`：
    //   后者每加一个名字就复制一遍已有集合，一部片 20 个标签就是 20 次递增复制；
    //   几千部片叠起来是平方级开销，而这段在调用方（UI）的协程上跑，标签一多点筛选就卡。
    val tagAcc = HashMap<String, MutableSet<String>>(keys.size)
    val actorAcc = HashMap<String, MutableSet<String>>(keys.size)
    fun merge(rows: List<MovieNameRow>, into: HashMap<String, MutableSet<String>>) {
        for (row in rows) into.getOrPut(row.mediaKey) { HashSet() }.add(row.name)
    }
    for (chunk in keys.chunked(KEY_CHUNK)) {
        runCatching { dao.tagNamesOf(chunk) }
            .onFailure { com.open115.pad.util.AppLog.w("WorksFilter", "批量查标签失败（${chunk.size} 条）", it) }
            .getOrDefault(emptyList()).let { merge(it, tagAcc) }
        runCatching { dao.actorNamesOf(chunk) }
            .onFailure { com.open115.pad.util.AppLog.w("WorksFilter", "批量查演员失败（${chunk.size} 条）", it) }
            .getOrDefault(emptyList()).let { merge(it, actorAcc) }
    }
    if (tagAcc.isEmpty() && actorAcc.isEmpty()) return emptyMap()
    val out = HashMap<String, CardFacets>(maxOf(tagAcc.size, actorAcc.size))
    for (key in tagAcc.keys + actorAcc.keys) {
        out[key] = CardFacets(
            tags = tagAcc[key]?.toSet() ?: emptySet(),
            actors = actorAcc[key]?.toSet() ?: emptySet(),
        )
    }
    return out
}

/**
 * `movies.genre` 这一列存的是 `动作 / 冒险 / 科幻`（扫描时用 " / " 拼的），拆开才能比。
 *
 * 顺带认 `|` 与 `,`：nfo 里一个 genre 标签塞多个时，扫描器也按这些分隔符拆过，
 * 落到列上只剩 " / " —— 这里多认两种只是为了老数据/手改数据不至于整串匹配不上。
 */
fun genreListOf(genre: String?): List<String> =
    genre?.split('/', '|', ',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

/** 这批作品里实际出现的选项 */
data class FilterFacets(
    val years: List<Int>,
    /**
     * 类型与标签的**完整列表**（去重后按出现次数排）。
     *
     * ★ 数据层不截断：默认只显示前 [MAX_KIND_CHOICES] 个是 UI 的事，用户点「展示全部」要能拿到全部。
     */
    val kinds: List<String>,
    /** 演员的**完整列表**（按出现次数排），与 kinds 一样不在数据层截断 */
    val actors: List<String>,
    /** 类型·标签是否超过默认展示数量（UI 据此显示「展示全部」入口） */
    val kindsTruncated: Boolean = false,
    /** 演员是否超过默认展示数量（UI 据此显示「展示全部」入口） */
    val actorsTruncated: Boolean = false,
) {
    val isEmpty: Boolean get() = years.isEmpty() && kinds.isEmpty() && actors.isEmpty()
}

/**
 * 演员 / 类型·标签**默认展示**多少个（按出现次数取前 N）。
 *
 * ★ 都不是硬上限：完整列表仍在 [FilterFacets.actors] / [FilterFacets.kinds] 里，
 *   弹窗上点「展示全部」就全放出来。默认只露高频词，是为了别让常用的几个
 *   埋在几百个冷门词里；chip 用懒加载网格，展开全量也不会一次性组合出成千上万个节点。
 */
const val MAX_ACTOR_CHOICES = 60
const val MAX_KIND_CHOICES = 60

/**
 * 现算选项：年份新的在前；类型/标签按**出现次数多的在前**（同次数按字典序，保证顺序稳定 ——
 * 顺序会变的话，用户勾完一项、列表重排、chip 位置跟着跳）。
 */
fun facetsOf(list: List<MovieCard>, extraOf: (MovieCard) -> CardFacets): FilterFacets {
    fun byCount(values: List<String>): List<String> = values
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .map { it.key }

    // 一次遍历摊平两组词，别为了"算截断"再把同一批数据 flatMap 两遍
    val kindsAll = ArrayList<String>(list.size * 4)
    val actorsAll = ArrayList<String>(list.size * 3)
    for (card in list) {
        val extra = extraOf(card)
        kindsAll += genreListOf(card.genre)
        kindsAll += extra.tags
        actorsAll += extra.actors
    }
    // byCount 的 key 天然去重：类型与标签里重复的词只出现一次
    val kindsCounted = byCount(kindsAll)
    val actorsCounted = byCount(actorsAll)
    return FilterFacets(
        years = list.mapNotNull { it.year }.distinct().sortedDescending(),
        kinds = kindsCounted,
        actors = actorsCounted,
        kindsTruncated = kindsCounted.size > MAX_KIND_CHOICES,
        actorsTruncated = actorsCounted.size > MAX_ACTOR_CHOICES,
    )
}
