package com.open115.pad.data.media

import com.open115.pad.data.ImageUrlResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 媒体库"删光了但还有残留"的兜底清理。
 *
 * 正常删库是按 pick_code 精确清缓存/历史的，但下面几类会漏网：
 *  - 旧版本删库时还没做缓存/历史清理，留下的孤儿字节；
 *  - 系列父行 / 分 CD 合成行的 `movies.videoPickCode` 是 null，可播放文件在 episodes 里，
 *    早先只按 movies 收 pick_code，分集的缩略图/nfo 与观看历史就清不到；
 *  - 扫描状态、扫描记录按库 id / 目录路径记，库没了它们没有引用方，但会一直躺着。
 *
 * 库表为空时这些数据已经没有意义（海报墙都进不去），启动时与删掉最后一个库后各清一次。
 * 有库时**不动**，避免把别的库还在用的东西误清。
 */
object MediaResidue {

    /** 库表为空才清；返回是否真的执行了清理。 */
    suspend fun clearIfNoLibraries(
        dao: MediaDao,
        mediaCache: MediaCache,
        imageUrlResolver: ImageUrlResolver,
        cacheDir: File,
    ): Boolean {
        if (dao.libraryCount() != 0) return false

        // 观影历史：没有库，就没有能点开的「继续观看」；历史行全是孤儿
        dao.clearWatchHistory()
        // 扫描状态/记录：库 id 与目录路径都已无主；留着还会让"重新建同路径的库"误判已扫过
        dao.clearAllScanState()
        dao.clearScanLogs()

        // 海报/背景/缩略图/剧照（media_img）与 nfo 解析结果（media_cache）
        mediaCache.clear()
        withContext(Dispatchers.IO) {
            ImageUrlResolver.clearMediaCache(cacheDir)
        }
        // 内存里那份 pickCode → 本地路径 的表同步失效：文件刚删，留着会让界面拿死路径去加载
        imageUrlResolver.invalidateResolvedPaths()
        return true
    }
}
