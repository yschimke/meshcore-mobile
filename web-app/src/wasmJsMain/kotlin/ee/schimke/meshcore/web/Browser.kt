@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package ee.schimke.meshcore.web

import ee.schimke.meshcore.components.ui.ChatStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/** This browser's localStorage. Messages stay here: they aren't shared through Wasmo. */
object BrowserStorage : ChatStorage {
  override fun get(key: String): String? = getItem(key)

  override fun set(key: String, value: String): Boolean = setItem(key, value)

  override fun remove(key: String) = removeItem(key)

  override fun keys(): List<String> = List(itemCount()) { keyAt(it) }.filterNotNull()
}

/**
 * The radio this tab is connected to, kept across a reload but not in a new tab, so the page can
 * connect to it again by itself. Cleared by Disconnect.
 */
object LastConnection {
  fun get(): String? = sessionGet()

  fun set(publicKey: String) = sessionSet(publicKey)

  fun clear() = sessionSet("")
}

/**
 * Makes the browser's Back close an open conversation instead of leaving the page. Opening one adds
 * a history entry; closing it in the app leaves that entry for the next conversation to reuse.
 */
object BrowserBack {
  private val mutableRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
  val requests: Flow<Unit> = mutableRequests

  init {
    onPopState { mutableRequests.tryEmit(Unit) }
  }

  fun chatOpenChanged(open: Boolean) = if (open) markChat() else Unit
}

private fun markChat(): Unit =
  js("{ if (!history.state?.meshcoreChat) history.pushState({meshcoreChat: true}, ''); }")

private fun onPopState(action: () -> Unit): Unit =
  js("{ addEventListener('popstate', () => action()); }")

private fun getItem(key: String): String? =
  js("(() => { try { return localStorage.getItem(key); } catch (_) { return null; } })()")

private fun setItem(key: String, value: String): Boolean =
  js(
    "(() => { try { localStorage.setItem(key, value); return true; } catch (_) { return false; } })()",
  )

private fun removeItem(key: String): Unit =
  js("{ try { localStorage.removeItem(key); } catch (_) {} }")

private fun itemCount(): Int =
  js("(() => { try { return localStorage.length; } catch (_) { return 0; } })()")

private fun keyAt(index: Int): String? = js("localStorage.key(index)")

private fun sessionGet(): String? =
  js(
    "(() => { try { return sessionStorage.getItem('meshcore-connected'); } catch (_) { return null; } })()",
  )

private fun sessionSet(publicKey: String): Unit =
  js("{ try { sessionStorage.setItem('meshcore-connected', publicKey); } catch (_) {} }")
