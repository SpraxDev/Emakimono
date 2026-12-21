package dev.sprax.emakimono

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

// adb shell am broadcast -n dev.sprax.emakimono/.RateLimitReceiver [--es host image] [--ei seconds 30]
// adb shell am broadcast -n dev.sprax.emakimono/.RateLimitReceiver --ez clear_log true
class RateLimitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra("clear_log", false)) {
            context.filesDir.resolve("rate-limit.log").delete()
            Log.i("RateLimit", "log cleared")
            return
        }
        val container = (context.applicationContext as EmakimonoApp).container
        val gate = if (intent.getStringExtra("host") == "image") container.imageGate else container.apiGate
        val seconds = intent.getIntExtra("seconds", 30).toLong()
        gate.onRateLimited(seconds, "debug")
        Log.i("RateLimit", "closed ${gate.host} for $seconds s")
    }
}
