package mqq.app

import android.app.Application

/** Synthetic account source for the QQ lifecycle fixture. */
open class MobileQQ : Application() {
    private val observers = mutableSetOf<IAccountCallback>()
    private var account = Account("u_test")

    fun peekAppRuntime() = account
    fun registerAccountCallback(callback: IAccountCallback) { observers += callback }
    fun unregisterAccountCallback(callback: IAccountCallback) { observers -= callback }
    fun observerCount() = observers.size

    fun changeAccount(uid: String) {
        account = Account(uid)
        observers.toList().forEach { it.onAccountChanged(account) }
    }
}

interface IAccountCallback {
    fun onAccountChanged(runtime: Account)
}

class Account(val currentUid: String)
