package com.trackr.core.database

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** 旧版本数据库里的城市区划码列名；只在历史建表与 8 -> 9 迁移里用 */
private const val LEGACY_CITY_CODE_COLUMN: String = "mygol" + "bsCityCode"

/**
 * 1 -> 2（第 14 步，收藏合一）：加 `favorite_item`，按现有数据填好，别的表一行不动。
 *
 * 顺序：先是收藏的车（按原来的 `position`），后面接路线（按收藏页原来的顺序：`sortOrder`，相同时按 `position`）。
 * sortOrder 从 0 连续编号。
 *
 * 分组：车原来没有分组，都是 null。路线用 `customGroupId`；它为 null 时，按收藏页原来的筛选规则补上
 * （`FavoritesGroupViewModel.isGroupInFavoriteGroup`：场景是上班通勤的算「commute」分组，名字里有「返程」的算「home」分组），
 * 只在那个分组还在时才补，用户看到的分组归属和升级前一样。`customGroupId` 指向已删分组的照原样保留。
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `favorite_item` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                "`refId` TEXT NOT NULL, `groupId` TEXT, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_favorite_item_groupId` ON `favorite_item` (`groupId`)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_favorite_item_sortOrder` ON `favorite_item` (`sortOrder`)")

        // 车：按 position 排名（position 相同时按 id），排在最前
        connection.execSQL(
            """
            INSERT OR REPLACE INTO `favorite_item` (`id`, `type`, `refId`, `groupId`, `sortOrder`)
            SELECT 'stop_' || f.id, 'STOP', f.id, NULL,
                (SELECT COUNT(*) FROM `favorite_line` f2
                    WHERE f2.position < f.position OR (f2.position = f.position AND f2.id < f.id))
            FROM `favorite_line` f
            """.trimIndent()
        )

        // 路线：按 (sortOrder, position) 排名，接在车后面
        connection.execSQL(
            """
            INSERT OR REPLACE INTO `favorite_item` (`id`, `type`, `refId`, `groupId`, `sortOrder`)
            SELECT 'route_' || r.id, 'ROUTE', r.id,
                CASE
                    WHEN r.customGroupId IS NOT NULL THEN r.customGroupId
                    WHEN r.category = 'COMMUTE' AND EXISTS (SELECT 1 FROM `favorite_group` WHERE id = 'commute') THEN 'commute'
                    WHEN instr(r.name, '返程') > 0 AND EXISTS (SELECT 1 FROM `favorite_group` WHERE id = 'home') THEN 'home'
                    ELSE NULL
                END,
                (SELECT COUNT(*) FROM `favorite_line`) +
                (SELECT COUNT(*) FROM `route` r2
                    WHERE r2.sortOrder < r.sortOrder OR (r2.sortOrder = r.sortOrder AND r2.position < r.position))
            FROM `route` r
            """.trimIndent()
        )
    }
}

/**
 * 2 -> 3（issue #38，分组颜色）：`favorite_group` 加一列可空的 `color`，老分组都是 null（不设颜色），别的不动。
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `favorite_group` ADD COLUMN `color` TEXT")
    }
}

/**
 * 3 -> 4（issue #47，收藏的站）：加一张空的 `favorite_station`，别的表不动。站在合一列表里的顺序和分组照样记在
 * `favorite_item`（type = `STATION`）。
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `favorite_station` (`id` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "`cityId` TEXT NOT NULL, `cityName` TEXT NOT NULL, `stopName` TEXT NOT NULL, `stopId` TEXT NOT NULL, " +
                "`physicalStId` TEXT NOT NULL, `namesakeStId` TEXT NOT NULL, `platformLabel` TEXT NOT NULL, " +
                "`wgsLat` REAL NOT NULL, `wgsLng` REAL NOT NULL, `source` TEXT NOT NULL, `$LEGACY_CITY_CODE_COLUMN` TEXT NOT NULL, " +
                "`addedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
    }
}

/**
 * 4 -> 5（issue #79，一起等 / 路线定时提醒）：`reminder` 加一列可空的 `routeGroupId`，老提醒都是 null（单线路），别的不动。
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `reminder` ADD COLUMN `routeGroupId` TEXT")
    }
}

/**
 * 5 -> 6（issue #82，定时提醒自动结束时间）：`reminder` 加两列可空的 `endHour`、`endMinute`，老提醒都是 null（不设结束时间）。
 */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `reminder` ADD COLUMN `endHour` INTEGER")
        connection.execSQL("ALTER TABLE `reminder` ADD COLUMN `endMinute` INTEGER")
    }
}

/**
 * 6 -> 7（城市数据更新中心）：加 `city_snapshot`（快照元数据）与 `city_sync_attempt`（同步记录）两张空表，
 * 老表一列不动、一行不动。快照文件本体在 App 私有目录，不进数据库。
 */
val MIGRATION_6_7: Migration = object : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `city_snapshot` (`versionId` TEXT NOT NULL, `fileName` TEXT NOT NULL, " +
                "`createdAtMillis` INTEGER NOT NULL, `cityCount` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, " +
                "`sha256` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, PRIMARY KEY(`versionId`))"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `city_sync_attempt` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`startedAtMillis` INTEGER NOT NULL, `finishedAtMillis` INTEGER NOT NULL, `trigger` TEXT NOT NULL, " +
                "`result` TEXT NOT NULL, `cityCount` INTEGER NOT NULL, `createdSnapshot` INTEGER NOT NULL, " +
                "`elapsedMillis` INTEGER NOT NULL, `errorMessage` TEXT, `versionId` TEXT, `fileName` TEXT)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_city_sync_attempt_startedAtMillis` ON `city_sync_attempt` (`startedAtMillis`)"
        )
    }
}

/**
 * 7 -> 8（远程静态数据磁盘缓存）：加一张空的 `remote_cache`，老表一列不动、一行不动。
 * 只存公开的公交静态数据（城市列表、全城线路等），不存任何用户数据。
 */
val MIGRATION_7_8: Migration = object : Migration(7, 8) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `remote_cache` (`cacheKey` TEXT NOT NULL, `category` TEXT NOT NULL, " +
                "`payloadJson` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, " +
                "PRIMARY KEY(`cacheKey`))"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_remote_cache_category` ON `remote_cache` (`category`)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_remote_cache_fetchedAt` ON `remote_cache` (`fetchedAt`)")
    }
}

/**
 * 8 -> 9（合规收口）：把历史列名（旧品牌城市码）统一改成中性的 `cityCode`，数据一行不动。
 *
 * 用「建新表 → 复制数据 → 删旧表 → 改名」重写四张表，而不是 `ALTER TABLE ... RENAME COLUMN`：
 * Android 系统自带的 SQLite 与 Robolectric 的旧版 SQLite 解析器都不支持 RENAME COLUMN，
 * 重写表结构在所有 Android 版本和迁移测试里行为一致。
 */
val MIGRATION_8_9: Migration = object : Migration(8, 9) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `favorite_line_new` (`id` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "`cityId` TEXT NOT NULL, `cityName` TEXT NOT NULL, `lineId` TEXT NOT NULL, `lineName` TEXT NOT NULL, " +
                "`lineNo` TEXT NOT NULL, `direction` INTEGER NOT NULL, `startStop` TEXT NOT NULL, `endStop` TEXT NOT NULL, " +
                "`targetStopId` TEXT NOT NULL, `targetStopName` TEXT NOT NULL, `targetOrder` INTEGER NOT NULL, " +
                "`totalStops` INTEGER NOT NULL, `wgsLat` REAL NOT NULL, `wgsLng` REAL NOT NULL, `source` TEXT NOT NULL, " +
                "`cityCode` TEXT NOT NULL, `addedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        connection.execSQL(
            "INSERT INTO `favorite_line_new` (`id`, `position`, `cityId`, `cityName`, `lineId`, `lineName`, `lineNo`, " +
                "`direction`, `startStop`, `endStop`, `targetStopId`, `targetStopName`, `targetOrder`, `totalStops`, " +
                "`wgsLat`, `wgsLng`, `source`, `cityCode`, `addedAtMillis`) " +
                "SELECT `id`, `position`, `cityId`, `cityName`, `lineId`, `lineName`, `lineNo`, `direction`, " +
                "`startStop`, `endStop`, `targetStopId`, `targetStopName`, `targetOrder`, `totalStops`, " +
                "`wgsLat`, `wgsLng`, `source`, `$LEGACY_CITY_CODE_COLUMN`, `addedAtMillis` FROM `favorite_line`"
        )
        connection.execSQL("DROP TABLE `favorite_line`")
        connection.execSQL("ALTER TABLE `favorite_line_new` RENAME TO `favorite_line`")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `favorite_station_new` (`id` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "`cityId` TEXT NOT NULL, `cityName` TEXT NOT NULL, `stopName` TEXT NOT NULL, `stopId` TEXT NOT NULL, " +
                "`physicalStId` TEXT NOT NULL, `namesakeStId` TEXT NOT NULL, `platformLabel` TEXT NOT NULL, " +
                "`wgsLat` REAL NOT NULL, `wgsLng` REAL NOT NULL, `source` TEXT NOT NULL, `cityCode` TEXT NOT NULL, " +
                "`addedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        connection.execSQL(
            "INSERT INTO `favorite_station_new` (`id`, `position`, `cityId`, `cityName`, `stopName`, `stopId`, " +
                "`physicalStId`, `namesakeStId`, `platformLabel`, `wgsLat`, `wgsLng`, `source`, `cityCode`, `addedAtMillis`) " +
                "SELECT `id`, `position`, `cityId`, `cityName`, `stopName`, `stopId`, `physicalStId`, `namesakeStId`, " +
                "`platformLabel`, `wgsLat`, `wgsLng`, `source`, `$LEGACY_CITY_CODE_COLUMN`, `addedAtMillis` FROM `favorite_station`"
        )
        connection.execSQL("DROP TABLE `favorite_station`")
        connection.execSQL("ALTER TABLE `favorite_station_new` RENAME TO `favorite_station`")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `route_candidate_line_new` (`routeId` TEXT NOT NULL, `legPosition` INTEGER NOT NULL, " +
                "`position` INTEGER NOT NULL, `cityId` TEXT NOT NULL, `cityName` TEXT NOT NULL, `lineId` TEXT NOT NULL, " +
                "`lineName` TEXT NOT NULL, `source` TEXT NOT NULL, `direction` INTEGER NOT NULL, `fromStopOrder` INTEGER NOT NULL, " +
                "`toStopOrder` INTEGER NOT NULL, `startStopName` TEXT NOT NULL, `endStopName` TEXT NOT NULL, `cityCode` TEXT, " +
                "PRIMARY KEY(`routeId`, `legPosition`, `position`), " +
                "FOREIGN KEY(`routeId`, `legPosition`) REFERENCES `route_leg`(`routeId`, `position`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        connection.execSQL(
            "INSERT INTO `route_candidate_line_new` (`routeId`, `legPosition`, `position`, `cityId`, `cityName`, `lineId`, " +
                "`lineName`, `source`, `direction`, `fromStopOrder`, `toStopOrder`, `startStopName`, `endStopName`, `cityCode`) " +
                "SELECT `routeId`, `legPosition`, `position`, `cityId`, `cityName`, `lineId`, `lineName`, `source`, " +
                "`direction`, `fromStopOrder`, `toStopOrder`, `startStopName`, `endStopName`, `$LEGACY_CITY_CODE_COLUMN` " +
                "FROM `route_candidate_line`"
        )
        connection.execSQL("DROP TABLE `route_candidate_line`")
        connection.execSQL("ALTER TABLE `route_candidate_line_new` RENAME TO `route_candidate_line`")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `reminder_new` (`id` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "`enabled` INTEGER NOT NULL, `hour` INTEGER NOT NULL, `minute` INTEGER NOT NULL, `daysOfWeek` TEXT NOT NULL, " +
                "`cityId` TEXT NOT NULL, `cityName` TEXT NOT NULL, `lineId` TEXT NOT NULL, `lineName` TEXT NOT NULL, " +
                "`direction` INTEGER NOT NULL, `endStopName` TEXT NOT NULL, `targetStopId` TEXT NOT NULL, " +
                "`targetStopName` TEXT NOT NULL, `targetOrder` INTEGER NOT NULL, `totalStops` INTEGER NOT NULL, " +
                "`dataSourceType` TEXT NOT NULL, `cityCode` TEXT, `autoStartLiveTracking` INTEGER NOT NULL, " +
                "`lastScheduledTriggerAt` INTEGER, `routeGroupId` TEXT, `endHour` INTEGER, `endMinute` INTEGER, " +
                "PRIMARY KEY(`id`))"
        )
        connection.execSQL(
            "INSERT INTO `reminder_new` (`id`, `position`, `enabled`, `hour`, `minute`, `daysOfWeek`, `cityId`, `cityName`, " +
                "`lineId`, `lineName`, `direction`, `endStopName`, `targetStopId`, `targetStopName`, `targetOrder`, " +
                "`totalStops`, `dataSourceType`, `cityCode`, `autoStartLiveTracking`, `lastScheduledTriggerAt`, " +
                "`routeGroupId`, `endHour`, `endMinute`) " +
                "SELECT `id`, `position`, `enabled`, `hour`, `minute`, `daysOfWeek`, `cityId`, `cityName`, `lineId`, " +
                "`lineName`, `direction`, `endStopName`, `targetStopId`, `targetStopName`, `targetOrder`, `totalStops`, " +
                "`dataSourceType`, `$LEGACY_CITY_CODE_COLUMN`, `autoStartLiveTracking`, `lastScheduledTriggerAt`, " +
                "`routeGroupId`, `endHour`, `endMinute` FROM `reminder`"
        )
        connection.execSQL("DROP TABLE `reminder`")
        connection.execSQL("ALTER TABLE `reminder_new` RENAME TO `reminder`")
    }
}

/** 全部迁移，按版本顺序。建库的地方统一加（[buildTrackrDatabase]） */
val TRACKR_MIGRATIONS: Array<Migration> = arrayOf(
    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9
)
