package com.open115.pad.data.media

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MovieEntity::class,
        EpisodeEntity::class,
        ActorEntity::class,
        MovieActorEntity::class,
        TagEntity::class,
        MovieTagEntity::class,
        ScanStateEntity::class,
        MediaLibraryEntity::class,
        WatchHistoryEntity::class,
        ScanLogEntity::class,
        DanmuCacheEntity::class,
    ],
    version = 23,
    exportSchema = false,
)
abstract class MediaDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao

    companion object {
        /** libraries 表增量补列，不动已有数据 */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE libraries ADD COLUMN rateLimitMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE libraries ADD COLUMN autoScanOnStart INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * 剧集分层：movies 加 seriesKey（分集指向所属系列）。
         *
         * 索引必须一起建：实体上声明了 `indices = [Index("seriesKey")]`，Room 开库时会拿
         * 迁移后的实际 schema 和实体声明对账，**少建索引会直接抛 "Migration didn't properly
         * handle"**。索引名用 Room 的默认规则 `index_<表>_<列>`。
         *
         * 旧数据全是 NULL（= 都是顶层条目），所以升级后海报墙表现不变，重扫一次才会把分集归位。
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE movies ADD COLUMN seriesKey TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_movies_seriesKey ON movies (seriesKey)")
            }
        }

        /**
         * 体积过滤：libraries 加 minVideoSizeMb。
         *
         * 默认 0 = 不过滤，所以升级后行为不变 —— 用户去库里设了阈值再重扫才会生效
         * （扫描期过滤，老数据不会自己消失）。
         */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE libraries ADD COLUMN minVideoSizeMb INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * 「彻底删除」要用的 file_id：movies 加 videoFid / nfoFid。
         *
         * 旧数据全是 NULL，所以升级后「彻底删除」对**没重扫过的**条目拿不到 id ——
         * 那种情况会明确提示"这条是旧索引，重扫一次才能彻底删除"，而不是静默只删本地。
         */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE movies ADD COLUMN videoFid TEXT")
                db.execSQL("ALTER TABLE movies ADD COLUMN nfoFid TEXT")
            }
        }

/**
     * 「彻底删除」要连图片一起删：movies 补 posterFid / fanartFid / thumbFid 与 thumbPickCode。
     *
     * 起因是用户实测：彻底删除后目录里只剩 poster.jpg / fanart.jpg / -thumb.jpg，
     * 等于没删干净。图片的 file_id 跟视频一样只有扫描时顺手存才拿得到。
     *
     * 旧数据全是 NULL，下一次扫描会补齐（增量扫描对"视频/nfo 都没变"的目录也会跳过，
     * 所以没重扫过的老条目仍然是"只有视频和 nfo 能删"）。
     */
    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE movies ADD COLUMN posterFid TEXT")
            db.execSQL("ALTER TABLE movies ADD COLUMN fanartFid TEXT")
            db.execSQL("ALTER TABLE movies ADD COLUMN thumbFid TEXT")
            db.execSQL("ALTER TABLE movies ADD COLUMN thumbPickCode TEXT")
        }
    }

    /**
     * 增量扫描改用**目录指纹**：scan_state 加 dirFingerprint。
     *
     * 起因是 upt 判据发现不了删除/改名/移入（详见 [dirFingerprintOf] 的注释）。
     * 老数据这一列是空串 → 与算出来的指纹不相等 → **每个目录会被重扫一遍**（就一次），
     * 重扫时补上指纹，之后恢复正常跳过。这是有意的：宁可多扫一轮，也不能让老数据
     * 一直带着"永远跳过"的错判。
     */
    private val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE scan_state ADD COLUMN dirFingerprint TEXT NOT NULL DEFAULT ''")
        }
    }

    /**
     * 剧照（`extrafanart/`）与演员头像（`.actors/`）：movies 加三列、actors 加两列。
     *
     * 老数据全是 NULL = 没有剧照、演员没头像，详情页表现跟以前一样（剧照区不出现、
     * 演员仍是药丸）。
     *
     * ★ 这两列只能靠重扫填上，而增量扫描的跳过判据（目录指纹）跟升级前**一模一样** ——
     *   照理该在这里把指纹清空、逼每个目录重扫一遍。没那么做：**增量扫描的跳过分支里
     *   加了"补数据"**（父目录列表里能看到侧挂素材目录、而库里还有行没补过时才列一次，
     *   见 MediaScanner），代价一样是每部片 1~2 次请求，但不用把整库重新索引一遍、
     *   也不用让用户莫名其妙等一次长扫描。
     */
    private val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE movies ADD COLUMN extraFanartPickCodes TEXT")
            db.execSQL("ALTER TABLE movies ADD COLUMN extraFanartDirCid TEXT")
            db.execSQL("ALTER TABLE movies ADD COLUMN actorsDirCid TEXT")
            db.execSQL("ALTER TABLE actors ADD COLUMN avatarPickCode TEXT")
            db.execSQL("ALTER TABLE actors ADD COLUMN avatarDirCid TEXT")
        }
    }

    /**
     * nfo 解析结果整份存一列（`movies.nfoJson`）：把解析补全到四十多个字段
     * （原名/标语/时长/国家/语言/编剧/合集/技术参数/音轨字幕/角色名…）之后，
     * 逐列建表要一次几十条 ALTER，且以后每加一个字段还要再来一次 —— 长尾字段一律进 JSON。
     *
     * 老库这一列是 NULL：详情页只显示原有字段，**重扫一次**（或详情页的按需自愈）补上。
     * 顺便把 nfo 的落盘缓存 key 升了一版（见 MediaScanner.NFO_CACHE_VERSION）——
     * 不升的话缓存里那些"只解析了 13 个字段"的旧结果会被继续命中，新字段永远是空的。
     */
    private val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE movies ADD COLUMN nfoJson TEXT")
        }
    }

    /**
     * 作品列表排序要用两个键：首映日期与入库时间（nfo 的 `<premiered>` / `<dateadded>`）。
     *
     * 提成独立列而不是每次 `json_extract(nfoJson, ...)`：JSON1 在 Android 各版本上不一定编进去，
     * 而 ORDER BY 走列是最稳的（以后还能加索引）。
     *
     * 老数据这两列是 NULL —— 排序会退化成"按本机索引时间"（见 DAO 里的兜底），
     * 重扫一次或打开详情页补上（解析器版本一起 +1 了，见 NfoParser.PARSER_VERSION）。
     */
    private val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE movies ADD COLUMN premiered TEXT")
            db.execSQL("ALTER TABLE movies ADD COLUMN dateAdded INTEGER")
        }
    }

    /**
     * 定时增量扫描（`libraries` 加两列）与观影历史（新表 `watch_history`）。
     *
     * 两列都靠 ALTER 增量补，不动已有数据：
     *  - `autoScanIntervalHours` 默认 0 = 不限间隔 → **老库行为完全不变**（原来的
     *    `autoScanOnStart` 仍是开关，间隔只是给它加了个"别太频繁"的上限）
     *  - `lastScanAt` 默认 0 = 从未扫过 → 第一次启动就会扫（与老行为一致）
     *
     * `watch_history` 是全新的空表，老数据无所谓。DDL 要跟实体一字不差地对上（列序无所谓，
     * 但类型/NOT NULL/主键/索引名都要一致）—— Room 打开库时会拿实体声明对账，不一致直接抛。
     */
    private val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE libraries ADD COLUMN autoScanIntervalHours INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE libraries ADD COLUMN lastScanAt INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS watch_history (" +
                    "itemKey TEXT NOT NULL, name TEXT NOT NULL, positionMs INTEGER NOT NULL, " +
                    "durationMs INTEGER NOT NULL, updatedAt INTEGER NOT NULL, local INTEGER NOT NULL, " +
                    "PRIMARY KEY(itemKey))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_watch_history_updatedAt ON watch_history (updatedAt)")
        }
    }

    /**
     * 扫描记录表 `scan_log`（媒体库自己的记录：何时扫的哪个库、结果、新增了哪些片）。
     *
     * 纯新增的空表，老数据无关。DDL 要跟 [ScanLogEntity] 一字不差地对上（类型/NOT NULL/主键/索引名）——
     * Room 打开库时拿实体声明对账，不一致直接抛。
     */
    private val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS scan_log (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, libraryId INTEGER NOT NULL, " +
                    "libraryName TEXT NOT NULL, at INTEGER NOT NULL, elapsedMs INTEGER NOT NULL, " +
                    "totalDirs INTEGER NOT NULL, doneDirs INTEGER NOT NULL, skippedDirs INTEGER NOT NULL, " +
                    "indexed INTEGER NOT NULL, postersFetched INTEGER NOT NULL, stopped INTEGER NOT NULL, " +
                    "newKeys TEXT NOT NULL)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_scan_log_at ON scan_log (at)")
        }
    }

    /**
     * 快速扫描（叶子剪枝）要的两组信息：
     *
     * - `scan_state` 加四列：`parentUpt` / `parentUet`（父目录列表里这个目录项自己的时间字段）、
     *   `hasSubDirs`（上次列它时有没有**会递归进去的**子目录；屏蔽目录不算）、`logicVersion`（扫描逻辑版本）。
     *   **老数据这四列是默认值** → `logicVersion = 0` ≠ 当前版本 → 全库每个目录先被列一次
     *   （补判据 + 顺便跑完既有的老数据自愈），之后才开始剪。
     * - `scan_log` 加两列：`mode`（全量/增量/快速）与 `listRequests`（本轮列目录次数，用来量化剪枝省了多少）。
     *
     * 增量模式（原行为）的判据（cloudUpt + dirFingerprint）**一个都没动** —— 快速模式是新加的一条路，
     * 出问题就把菜单里的"快速扫描"停用即可，不影响旧路径。
     */
    private val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE scan_state ADD COLUMN parentUpt INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE scan_state ADD COLUMN parentUet INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE scan_state ADD COLUMN hasSubDirs INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE scan_state ADD COLUMN logicVersion INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE scan_log ADD COLUMN mode TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE scan_log ADD COLUMN listRequests INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** DB v16：弹幕缓存表（实验室：弹幕）—— 新表，旧数据原样保留 */
    private val MIGRATION_15_16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS danmu_cache (" +
                    "pickCode TEXT NOT NULL PRIMARY KEY, " +
                    "episodeId TEXT NOT NULL, " +
                    "animeTitle TEXT NOT NULL, " +
                    "episodeTitle TEXT NOT NULL, " +
                    "matchedAt INTEGER NOT NULL, " +
                    "commentsJson TEXT, " +
                    "commentsAt INTEGER NOT NULL, " +
                    "commentCount INTEGER NOT NULL)",
            )
        }
    }

    /**
     * DB v17：定时扫描可选方式（`libraries.autoScanMode`）。
     *
     * 默认空串 = 老库 → 一律落回**增量**（见 `autoScanModeOrDefault`），升级后行为一字不变：
     * 谁也没被悄悄改成快速扫描。用户去库里选"快速"才走那条路。
     * 是否启用定时扫描仍是原来的 `autoScanOnStart`（不选 = 关掉它）。
     */
    private val MIGRATION_16_17 = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE libraries ADD COLUMN autoScanMode TEXT NOT NULL DEFAULT ''")
        }
    }

    /**
     * DB v18：阶梯限速与"每 100 个目录休息"（`libraries.rateTiered` / `tierRestMinutes`）。
     *
     * 两列默认都是"关"→ 老库行为完全不变（还是那个定死的 `rateLimitMs`），
     * 用户在库编辑框里打开才生效。
     */
    private val MIGRATION_17_18 = object : Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE libraries ADD COLUMN rateTiered INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE libraries ADD COLUMN tierRestMinutes INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** 媒体库可拖动排序：加一列序号。老库全是 0 → 排序退化成"新建的在最前"，顺序不变 */
    private val MIGRATION_18_19 = object : Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE libraries ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * AI 翻译缓存：movies 加四列。老库全是 NULL/0 = 没有翻译，行为不变。
     * 只存译文，原 `title`/`plot` 不动；`zhSourceHash` 让重新刮削后的旧译文自动失效。
     */
    private val MIGRATION_19_20 = object : Migration(19, 20) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE movies ADD COLUMN titleZh TEXT")
            db.execSQL("ALTER TABLE movies ADD COLUMN plotZh TEXT")
            db.execSQL("ALTER TABLE movies ADD COLUMN zhSourceHash TEXT")
            db.execSQL("ALTER TABLE movies ADD COLUMN zhAt INTEGER NOT NULL DEFAULT 0")
        }
    }

    private val MIGRATION_20_21 = object : Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 拼音/首字母只在客户端算，DB 加两列 + 索引；老数据由启动回填（MediaDao.moviesWithoutPinyin）
            db.execSQL("ALTER TABLE movies ADD COLUMN titlePinyin TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE movies ADD COLUMN titleInitials TEXT NOT NULL DEFAULT ''")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_movies_titlePinyin ON movies(titlePinyin)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_movies_titleInitials ON movies(titleInitials)")
        }
    }

    /** 目录树扫描（网页 cookie 能力）：scan_state 加名字集合哈希一列。老行空串 = 下轮树扫描补上 */
    private val MIGRATION_21_22 = object : Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE scan_state ADD COLUMN treeFingerprint TEXT NOT NULL DEFAULT ''")
        }
    }

    /**
     * 媒体库索引性能：扫描/清理按目录键、目录路径、视频 pick_code 查 movies/watch_history join，
     * scan_state 也按路径清理/列举。这些列之前都没索引，单个目录处理就会全表扫一遍 movies。
     */
    private val MIGRATION_22_23 = object : Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS index_movies_sourceDirKey ON movies (sourceDirKey)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_movies_dirPath ON movies (dirPath)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_movies_videoPickCode ON movies (videoPickCode)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_scan_state_dirPath ON scan_state (dirPath)")
        }
    }

    fun build(context: Context): MediaDatabase =
        Room.databaseBuilder(context, MediaDatabase::class.java, "media.db")
            .addMigrations(
                MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
                MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17,
                MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21,
                MIGRATION_21_22, MIGRATION_22_23,
            )
            .fallbackToDestructiveMigration()
            .build()
}
}
