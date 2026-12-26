package ee.schimke.meshcore.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import de.infix.testBalloon.framework.core.testSuite
import java.nio.file.Files
import kotlin.io.path.Path
import kotlin.io.path.deleteRecursively
import kotlin.test.assertEquals

@OptIn(kotlin.io.path.ExperimentalPathApi::class)
val MeshcoreDatabaseMigrationTest by testSuite {
  test("1 to 2 keeps messages and counts them as read") {
    val directory = Files.createTempDirectory("meshcore-migration")
    try {
      val helper =
        MigrationTestHelper(
          schemaDirectoryPath = Path("schemas"),
          databasePath = directory.resolve("meshcore.db"),
          driver = BundledSQLiteDriver(),
          databaseClass = MeshcoreDatabase::class,
        )
      helper.createDatabase(1).apply {
        execSQL(
          "INSERT INTO device (id, label, transportType, isFavorite, lastConnectedAtMs) " +
            "VALUES ('ble:aa', 'Node', 'BLE', 0, 0)",
        )
        execSQL(
          "INSERT INTO message (deviceId, kind, direction, channelIndex, text, " +
            "timestampEpochMs, textType, status) " +
            "VALUES ('ble:aa', 'CHANNEL', 'RECEIVED', 0, 'hello', 1000, 0, 'SENT')",
        )
        close()
      }

      val migrated = helper.runMigrationsAndValidate(2)

      migrated.prepare("SELECT text, isRead FROM message").use { statement ->
        assertEquals(true, statement.step())
        assertEquals("hello", statement.getText(0))
        assertEquals(1L, statement.getLong(1))
        assertEquals(false, statement.step())
      }
      migrated.close()
    } finally {
      directory.deleteRecursively()
    }
  }
}
