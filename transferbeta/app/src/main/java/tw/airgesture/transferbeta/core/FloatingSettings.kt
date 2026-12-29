package tw.airgesture.transferbeta.core
import android.content.Context
object FloatingSettings {
    private fun pref(c:Context)=c.getSharedPreferences("floating_control_settings",Context.MODE_PRIVATE)
    fun int(c:Context,k:String,default:Int,min:Int,max:Int)=pref(c).getInt(k,default).coerceIn(min,max)
    fun bool(c:Context,k:String,default:Boolean=true)=pref(c).getBoolean(k,default)
    fun dwellIndex(c:Context)=int(c,"dwell",1,0,2)
    fun dwellMs(c:Context)=longArrayOf(1000L,2000L,3000L)[dwellIndex(c)]
    fun range(c:Context)=int(c,"cursor_range",2,0,3)
    fun cursorSpeedIndex(c:Context)=int(c,"cursor_speed",1,0,2)
    fun pointerSpeed(c:Context)=floatArrayOf(.25f,.45f,.75f)[cursorSpeedIndex(c)]
    fun actionFeedback(c:Context)=bool(c,"action_feedback_enabled")
    fun palmPositionEnabled(c:Context)=bool(c,"palm_position_enabled")
    fun power(c:Context)=int(c,"power_mode",1,0,2)
    fun customPower(c:Context)=bool(c,"custom_power",false)
    fun activeMs(c:Context)=int(c,"power_active_ms",165,115,250)
    fun idleMs(c:Context)=int(c,"power_idle_ms",1550,800,3000)
    fun keepAliveMs(c:Context)=int(c,"power_keep_alive_ms",2200,500,5000)
    fun deepIdleMs(c:Context)=int(c,"power_deep_idle_ms",2100,1000,4000)
    fun powerTuning(c:Context)= if (!customPower(c)) null else AdaptivePowerPolicy.Tuning(
        activeMs(c).toLong(),idleMs(c).toLong(),keepAliveMs(c).toLong(),deepIdleMs(c).toLong())
    fun gestureCamera(c:Context)=bool(c,"gesture_camera_enabled")
    fun pauseInGames(c:Context)=bool(c,"pause_in_games")
    fun sensitivity(c:Context)=int(c,"swipe_sensitivity",1,0,2)
    fun swipeEnabled(c:Context)=bool(c,"swipe_enabled")
    fun pointerEnabled(c:Context)=bool(c,"pointer_enabled")
    fun singleEnabled(c:Context)=bool(c,"single_enabled")
    fun repeatEnabled(c:Context)=bool(c,"repeat_enabled")
    fun swipeDistancePercent(c:Context)=int(c,"swipe_distance",13,6,25)
    fun swipeDistance(c:Context)= (swipeDistancePercent(c) / 100f *
        floatArrayOf(1.25f,1f,.75f)[sensitivity(c)]).coerceIn(.045f,.32f)
    fun swipeAmountPercent(c:Context)=int(c,"swipe_amount",44,20,70)
    fun swipeAmount(c:Context)=swipeAmountPercent(c)/100f
    fun stableMs(c:Context)=int(c,"click_stability",100,0,400).toLong()
    fun repeatDelayMs(c:Context)=int(c,"repeat_delay",500,300,2000).toLong()
    fun repeatIntervalMs(c:Context)=int(c,"repeat_interval",200,150,1000).toLong()
    fun youtubeShortsMode(c:Context)=int(c,"youtube_shorts_mode",0,0,2)
    fun saveInt(c:Context,k:String,v:Int)=pref(c).edit().putInt(k,v).apply()
    fun saveBool(c:Context,k:String,v:Boolean)=pref(c).edit().putBoolean(k,v).apply()
    fun resetGestureSettings(c:Context) {
        val keys = listOf("dwell","cursor_range","cursor_speed","swipe_sensitivity",
            "swipe_enabled","pointer_enabled","single_enabled","repeat_enabled",
            "swipe_distance","swipe_amount","click_stability","repeat_delay","repeat_interval",
            "youtube_shorts_mode","action_feedback_enabled","palm_position_enabled","power_mode","pause_in_games","custom_power", "power_active_ms","power_idle_ms","power_keep_alive_ms","power_deep_idle_ms")
        val editor=pref(c).edit()
        keys.forEach { editor.remove(it) }
        editor.apply()
    }
}
