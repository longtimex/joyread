package com.joyread.android

import com.google.gson.Gson
import com.joyread.android.data.local.JoyReadDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * A1：Room 迁移测试（在 JVM 上用真实 SQLite 跑，不需要真机）。
 *
 * 为什么值得这么做：
 * 迁移写错（列名拼错、类型不一致、少建一张表）时，Room 只会在**用户升级安装后第一次启动**时抛
 * "Migration didn't properly handle"，表现为闪退。方案的风险表里这一条排在第一位。
 *
 * 做法：用 v2 的真实结构建一个空库 → 依次执行 MIGRATION_2_3、MIGRATION_3_4 的 SQL →
 * 把结果和 Room 编译期导出的 schemas/…/4.json 逐列、逐索引比对。
 */
class MigrationSqlTest {

    /** v2 的真实结构（依据 v2 时期的 Entities.kt 还原，Room 生成的建表语句形态）。 */
    private val v2Ddl = listOf(
        "CREATE TABLE IF NOT EXISTS `local_book` (`bookId` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
            "`author` TEXT NOT NULL, `format` TEXT NOT NULL, `fileSha256` TEXT NOT NULL, " +
            "`totalWords` INTEGER NOT NULL, `localFilePath` TEXT, `shelfGroup` TEXT NOT NULL, " +
            "`cachedOffline` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`bookId`))",
        "CREATE INDEX IF NOT EXISTS `index_local_book_fileSha256` ON `local_book` (`fileSha256`)",

        "CREATE TABLE IF NOT EXISTS `local_progress` (`bookId` INTEGER NOT NULL, `locator` TEXT NOT NULL, " +
            "`progressPct` REAL NOT NULL, `chapterTitle` TEXT NOT NULL, `version` INTEGER NOT NULL, " +
            "`clientUpdatedAt` INTEGER NOT NULL, `lastSyncedAt` INTEGER NOT NULL, `dirty` INTEGER NOT NULL, " +
            "PRIMARY KEY(`bookId`))",

        "CREATE TABLE IF NOT EXISTS `local_annotation` (`annotationUuid` TEXT NOT NULL, `bookId` INTEGER NOT NULL, " +
            "`startLocator` TEXT NOT NULL, `endLocator` TEXT NOT NULL, `quoteText` TEXT NOT NULL, " +
            "`noteContent` TEXT NOT NULL, `color` TEXT NOT NULL, `tagsJson` TEXT NOT NULL, " +
            "`version` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
            "PRIMARY KEY(`annotationUuid`))",
        "CREATE INDEX IF NOT EXISTS `index_local_annotation_bookId_deleted` ON `local_annotation` (`bookId`, `deleted`)",

        "CREATE TABLE IF NOT EXISTS `local_review_card` (`cardId` INTEGER NOT NULL, `annotationUuid` TEXT NOT NULL, " +
            "`bookTitle` TEXT NOT NULL, `frontPrompt` TEXT NOT NULL, `backAnswer` TEXT NOT NULL, " +
            "`easinessFactor` REAL NOT NULL, `intervalDays` INTEGER NOT NULL, `repetitions` INTEGER NOT NULL, " +
            "`nextReviewAt` INTEGER NOT NULL, PRIMARY KEY(`cardId`))",
        "CREATE INDEX IF NOT EXISTS `index_local_review_card_nextReviewAt` ON `local_review_card` (`nextReviewAt`)",

        "CREATE TABLE IF NOT EXISTS `sync_meta` (`userId` INTEGER NOT NULL, `lastServerVersion` INTEGER NOT NULL, " +
            "`deviceId` TEXT NOT NULL, `lastSyncTimestamp` INTEGER NOT NULL, PRIMARY KEY(`userId`))",

        "CREATE TABLE IF NOT EXISTS `sync_pending_queue` (`clientRequestId` TEXT NOT NULL, " +
            "`entityType` TEXT NOT NULL, `entityKey` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, " +
            "`status` TEXT NOT NULL, `retryCount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
            "PRIMARY KEY(`clientRequestId`))",
        "CREATE INDEX IF NOT EXISTS `index_sync_pending_queue_status_createdAt` " +
            "ON `sync_pending_queue` (`status`, `createdAt`)"
    )

    @Test
    fun `migration from v2 ends with exactly the schema Room expects at v5`() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { st ->
                v2Ddl.forEach { st.execute(it) }
                JoyReadDatabase.MIGRATION_2_3_SQL.forEach { st.execute(it) }
                JoyReadDatabase.MIGRATION_3_4_SQL.forEach { st.execute(it) }
                JoyReadDatabase.MIGRATION_4_5_SQL.forEach { st.execute(it) }
            }

            val schema = loadSchema("5.json")
            val entities = schema["database"].asJsonObject["entities"].asJsonArray
            assertTrue("schema 里应当有实体定义", entities.size() > 0)

            for (element in entities) {
                val entity = element.asJsonObject
                val table = entity["tableName"].asString
                val actualColumns = columnsOf(conn, table)
                assertTrue("迁移后缺少表 $table", actualColumns.isNotEmpty())

                val expectedFields = entity["fields"].asJsonArray
                val expectedNames = expectedFields.map { it.asJsonObject["columnName"].asString }
                assertEquals(
                    "表 $table 的列集合与实体不一致",
                    expectedNames.toSet(),
                    actualColumns.keys
                )

                val primaryKeys = entity["primaryKey"]?.asJsonObject
                    ?.get("columnNames")?.asJsonArray?.map { it.asString } ?: emptyList()

                for (field in expectedFields) {
                    val f = field.asJsonObject
                    val name = f["columnName"].asString
                    val column = actualColumns.getValue(name)
                    assertEquals(
                        "表 $table 的列 $name 类型不一致",
                        f["affinity"].asString.uppercase(),
                        column.type.uppercase()
                    )
                    assertEquals(
                        "表 $table 的列 $name 非空约束不一致",
                        f["notNull"].asBoolean,
                        column.notNull
                    )
                    if (name in primaryKeys) {
                        assertTrue("表 $table 的主键列 $name 未标记为主键", column.pkPosition > 0)
                    } else {
                        assertEquals("表 $table 的非主键列 $name 被误设为主键", 0, column.pkPosition)
                    }
                }

                val expectedIndices = entity["indices"]?.asJsonArray?.map {
                    it.asJsonObject["name"].asString
                }?.toSet() ?: emptySet()
                assertEquals(
                    "表 $table 的索引不一致",
                    expectedIndices,
                    explicitIndicesOf(conn, table)
                )
            }
        }
    }

    private data class ColumnInfo(val type: String, val notNull: Boolean, val pkPosition: Int)

    private fun columnsOf(conn: Connection, table: String): Map<String, ColumnInfo> {
        val result = LinkedHashMap<String, ColumnInfo>()
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                while (rs.next()) {
                    result[rs.getString("name")] = ColumnInfo(
                        type = rs.getString("type").orEmpty(),
                        notNull = rs.getInt("notnull") == 1,
                        pkPosition = rs.getInt("pk")
                    )
                }
            }
        }
        return result
    }

    /** 只取用户显式创建的索引（origin='c'），忽略主键/唯一约束自动生成的。 */
    private fun explicitIndicesOf(conn: Connection, table: String): Set<String> {
        val names = mutableSetOf<String>()
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA index_list(`$table`)").use { rs ->
                while (rs.next()) {
                    if (rs.getString("origin") == "c") names.add(rs.getString("name"))
                }
            }
        }
        return names
    }

    private fun loadSchema(name: String) = Gson().fromJson(
        resolveSchemaFile(name).readText(Charsets.UTF_8),
        com.google.gson.JsonObject::class.java
    )

    /** 单元测试的工作目录是模块目录，兼容从仓库根目录跑的情况。 */
    private fun resolveSchemaFile(name: String): File {
        val candidates = listOf(
            File("schemas/com.joyread.android.data.local.JoyReadDatabase/$name"),
            File("app/schemas/com.joyread.android.data.local.JoyReadDatabase/$name")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("找不到 schema 文件 $name，请确认 exportSchema 已开启并已提交 app/schemas/")
    }
}
