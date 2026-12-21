package dev.sprax.emakimono

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// adb shell am broadcast -n dev.sprax.emakimono/.SeedSessionReceiver --es refresh_token "$TOKEN"
class SeedSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.getStringExtra("refresh_token")
        if (token == null) {
            Log.w(TAG, "no refresh_token extra")
            return
        }
        val sessions = (context.applicationContext as EmakimonoApp).container.sessions
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                sessions.loginWithRefreshToken(token)
                Log.i(TAG, "session seeded")
            } catch (e: Exception) {
                Log.w(TAG, "seeding failed: ${e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }
}

private const val TAG = "SeedSession"
