package ee.schimke.meshcore.wasmo

import wasmo.sql.get
import wit.wasmo.http.v0_1_0.HttpRequest
import wit.wasmo.http.v0_1_0.HttpResponse
import wit.wasmo.http.v0_1_0.HttpService
import wit.wasmo.jobs.v0_1_0.JobHandler
import wit.wasmo.jobs.v0_1_0.JobHandlerFactory
import wit.wasmo.platform.v0_1_0.Wasmo

/** MeshCore's server side on Wasmo: the list of radios, shared by the owner's browsers. */
class MeshcoreBackend(private val host: Wasmo.Host) : Wasmo.Guest {
  // Wasmo's JVM loader creates an app for every call and never closes it, so each call opens and
  // closes its own database handle.
  override val httpService =
    object : HttpService {
      override suspend fun execute(request: HttpRequest): HttpResponse =
        host.sqlDatabaseFactory.get().use {
          val db = MeshcoreDb(it)
          MeshcoreHttpService(db).execute(request)
        }
    }

  override val jobHandlerFactory =
    object : JobHandlerFactory {
      override fun get(name: String): JobHandler = error("unexpected job queue: $name")
    }

  override suspend fun afterInstall(oldVersion: Long, newVersion: Long) {
    host.sqlDatabaseFactory.get().use { MeshcoreDb(it).ensureSchema() }
  }
}
