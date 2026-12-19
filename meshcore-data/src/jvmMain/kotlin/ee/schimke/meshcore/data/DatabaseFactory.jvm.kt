package ee.schimke.meshcore.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

actual fun createMeshcoreDatabase(platformContext: Any?): MeshcoreDatabase {
  val dbFile = File(System.getProperty("user.home"), ".meshcore/meshcore.db")
  val parent = dbFile.parentFile
  if (parent != null) {
    parent.mkdirs()
    runCatching {
      Files.setPosixFilePermissions(parent.toPath(), PosixFilePermissions.fromString("rwx------"))
    }
  }
  if (!dbFile.exists()) {
    dbFile.createNewFile()
  }
  runCatching {
    Files.setPosixFilePermissions(dbFile.toPath(), PosixFilePermissions.fromString("rw-------"))
  }
  return Room.databaseBuilder<MeshcoreDatabase>(name = dbFile.absolutePath)
    .setDriver(BundledSQLiteDriver())
    .build()
}
