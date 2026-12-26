package app.lawnchair.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.util.MainThreadInitializedObject
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.plus
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class RootHelperManager(private val context: Context) {
    private val scope = MainScope() + CoroutineName("RootHelperManager")
    private val prefs = PreferenceManager2.getInstance(context)
    private val isAvailableDeferred by lazy {
        scope.async(Dispatchers.IO) {
            Shell.rootAccess()
        }
    }
    private var rootHelperDeferred: Deferred<IRootHelper>? = null

    suspend fun isAvailable() = isAvailableDeferred.await()

    @Throws(RootNotAvailableException::class)
    suspend fun getService(): IRootHelper {
        prefs.autoLaunchRoot.set(isAvailable())

        if (!isAvailable()) throw RootNotAvailableException()

        if (rootHelperDeferred == null) {
            rootHelperDeferred = scope.async {
                bindImpl { rootHelperDeferred = null }
            }
        }
        return try {
            rootHelperDeferred!!.await()
        } catch (e: Exception) {
            rootHelperDeferred = null
            throw e
        }
    }

    private suspend fun bindImpl(onDisconnected: () -> Unit): IRootHelper {
        return withContext(Dispatchers.IO) {
            val intent = Intent(context, RootHelper::class.java)
            withTimeout(BIND_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    val connection = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName, service: IBinder) {
                            if (cont.isActive) {
                                cont.resume(IRootHelper.Stub.asInterface(service))
                            }
                        }

                        override fun onServiceDisconnected(name: ComponentName) {
                            onDisconnected()
                        }
                    }
                    RootService.bind(intent, connection)
                }
            }
        }
    }

    companion object {
        private const val BIND_TIMEOUT_MS = 3_000L
        val INSTANCE = MainThreadInitializedObject(::RootHelperManager)
    }
}
