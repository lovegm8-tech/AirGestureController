package tw.airgesture.transferbeta

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.*
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import tw.airgesture.transferbeta.core.FloatingSettings as S
import tw.airgesture.transferbeta.core.LegacyUpdateCleanup

/** Keep component/package names unchanged so installed users retain the accessibility grant. */
class TransferActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var master: Switch
    private lateinit var root: LinearLayout
    private var changing = false
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) enable() else refresh()
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    private val ticker = object : Runnable {
        override fun run() { refresh(); main.postDelayed(this, 500) }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        LegacyUpdateCleanup.run(this)
        buildHome()
    }
    override fun onResume() { super.onResume(); main.removeCallbacks(ticker); ticker.run() }
    override fun onPause() { main.removeCallbacks(ticker); super.onPause() }
    private fun dp(n: Int) = (resources.displayMetrics.density * n).toInt()
    private fun label(value: String, size: Float = 15f) = TextView(this).apply {
        text = value; textSize = size; setTextColor(0xff213247.toInt()); setPadding(0,dp(5),0,dp(5))
    }
    private fun panel(title: String, collapsible: Boolean = false, expanded: Boolean = true): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14),dp(9),dp(14),dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat(); setColor(Color.WHITE)
                setStroke(dp(1),0xffd8e2ed.toInt())
            }
        }
        root.addView(box, LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,dp(8),0,dp(8)) })
        if (!collapsible) {
            box.addView(label(title,19f))
            return box
        }
        val body=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            visibility=if(expanded) View.VISIBLE else View.GONE
        }
        box.addView(Button(this).apply {
            isAllCaps=false
            text = "$title ${if(expanded) "▴" else "▾"}"
            setOnClickListener {
                val show=body.visibility!=View.VISIBLE
                body.visibility=if(show) View.VISIBLE else View.GONE
                text="$title ${if(show) "▴" else "▾"}"
            }
        })
        box.addView(body)
        return body
    }
    private fun button(panel: LinearLayout, title: String, action: () -> Unit) {
        panel.addView(Button(this).apply { text = title; isAllCaps = false; setOnClickListener { action() } })
    }
    private fun toggle(panel: LinearLayout, title: String, key: String, initial: Boolean) {
        panel.addView(Switch(this).apply {
            text = "$title（標準：${if(key=="custom_power") "關閉" else "開啟"}）"; isChecked = initial
            setOnCheckedChangeListener { _, enabled -> S.saveBool(this@TransferActivity,key,enabled); reload() }
        })
    }
    private fun choose(panel: LinearLayout, title: String, key: String, options: Array<String>, selected: Int) {
        val standard = when(key) { "cursor_range" -> 2; "youtube_shorts_mode" -> 0; else -> 1 }
        var current=selected
        panel.addView(Button(this).apply {
            fun caption() = "$title：${options[current]}（標準：${options[standard]}）"
            text=caption(); isAllCaps=false
            setOnClickListener {
                AlertDialog.Builder(this@TransferActivity).setTitle(title)
                    .setSingleChoiceItems(options,current) { dialog,index ->
                        current=index
                        S.saveInt(this@TransferActivity,key,index); reload()
                        text=caption(); dialog.dismiss()
                    }.setNegativeButton("取消",null).show()
            }
        })
    }
    private fun slider(panel: LinearLayout, title: String, key: String, min: Int, max: Int, value: Int, unit: String) {
        val standard = when(key) {
            "swipe_distance" -> 13
            "swipe_amount" -> 44
            "click_stability" -> 100
            "repeat_delay" -> 500
            "repeat_interval" -> 200
            "power_active_ms" -> 165
            "power_idle_ms" -> 1550
            "power_keep_alive_ms" -> 2200
            "power_deep_idle_ms" -> 2100
            else -> value
        }
        fun sliderCaption(v: Int) = "$title：$v $unit（標準：$standard $unit）"
        val caption = label(sliderCaption(value))
        panel.addView(caption)
        panel.addView(SeekBar(this).apply {
            this.max = max-min
            progress=value-min
            contentDescription=title
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, user: Boolean) {
                    caption.text=sliderCaption(progress+min)
                    if(user) S.saveInt(this@TransferActivity,key,progress+min)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) { reload() }
            })
        })
    }
    private fun granted(permission: String)=ContextCompat.checkSelfPermission(this,permission)==PackageManager.PERMISSION_GRANTED
    private fun enable() {
        if (!granted(Manifest.permission.CAMERA)) { cameraPermission.launch(Manifest.permission.CAMERA); return }
        S.saveBool(this,"gesture_camera_enabled",true)
        ContextCompat.startForegroundService(this,Intent(this,GlobalGestureService::class.java).setAction(GlobalGestureService.ACTION_START))
        refresh()
    }
    private fun disable() {
        S.saveBool(this,"gesture_camera_enabled",false)
        stopService(Intent(this,GlobalGestureService::class.java)); refresh()
    }
    private fun reload() {
        if (GlobalGestureService.isActive)
            startService(Intent(this,GlobalGestureService::class.java).setAction(GlobalGestureService.ACTION_SETTINGS_CHANGED))
    }
    private fun refresh() {
        if (!::status.isInitialized) return
        val active = GlobalGestureService.isActive && S.gestureCamera(this)
        changing=true; master.isChecked=active; changing=false
        status.text = when {
            !active -> "已停止"
            !GlobalGrabAccessibilityService.isConnected -> "待命 · 請開啟無障礙服務"
            GlobalGestureService.isPausedForGame -> "遊戲中 · 暫停"
            else -> "執行中 · " + GlobalGestureService.lastPose
        } + "\n" + GlobalGrabAccessibilityService.lastControlStatus +
            "\n辨識：${GlobalGestureService.inferences} 次 · 指令：${GlobalGestureService.actionCount} 次"
    }
    private fun buildHome() {
        root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(32))
            setBackgroundColor(0xfff2f6fa.toInt())
        }
        root.addView(label("懸浮操作",28f))
        root.addView(label("v${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}） · 純手勢控制"))
        val home=panel("操作總覽")
        master=Switch(this).apply {
            text="前鏡頭手勢總開關"
            isChecked=GlobalGestureService.isActive && S.gestureCamera(this@TransferActivity)
            setOnCheckedChangeListener { _, enabled -> if(!changing) { if(enabled) enable() else disable() } }
        }
        home.addView(master)
        status=label("等待狀態"); home.addView(status)
        button(home,"返回桌面 · 開始使用") { moveTaskToBack(true) }
        button(home,"手勢操作測試區") { startActivity(Intent(this,GestureTestActivity::class.java)) }
        val setup=panel("初次使用權限",true,!granted(Manifest.permission.CAMERA) || !GlobalGrabAccessibilityService.isConnected)
        button(setup,"相機權限") { cameraPermission.launch(Manifest.permission.CAMERA) }
        button(setup,"無障礙服務設定") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button(setup,"懸浮提示權限") { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+packageName))) }
        if(Build.VERSION.SDK_INT>=33) button(setup,"通知權限") { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        val swipe=panel("✋ 張掌滑動",true,false)
        swipe.addView(label("上下滑動、向右返回、向左橫滑"))
        toggle(swipe,"啟用滑動","swipe_enabled",S.swipeEnabled(this))
        choose(swipe,"靈敏度","swipe_sensitivity",arrayOf("低","標準","高"),S.sensitivity(this))
        slider(swipe,"觸發距離","swipe_distance",6,25,S.swipeDistancePercent(this),"%")
        slider(swipe,"畫面滑動幅度","swipe_amount",20,70,S.swipeAmountPercent(this),"%")
        val click=panel("✊ 張掌 → 握拳",true,false)
        click.addView(label("在一般 App 點擊畫面中央；YouTube 單次播放／暫停。"))
        toggle(click,"單次點擊","single_enabled",S.singleEnabled(this))
        slider(click,"手勢穩定時間","click_stability",0,400,S.stableMs(this).toInt(),"ms")
        toggle(click,"持續握拳連點","repeat_enabled",S.repeatEnabled(this))
        slider(click,"開始連點等待","repeat_delay",300,2000,S.repeatDelayMs(this).toInt(),"ms")
        slider(click,"連點間隔","repeat_interval",150,1000,S.repeatIntervalMs(this).toInt(),"ms")
        click.addView(label("鬆手或手離開鏡頭即停止；實際頻率受辨識與系統觸控速度限制。YouTube 不連點。"))
        val pointer=panel("☝ 食指游標",true,false)
        toggle(pointer,"啟用食指游標","pointer_enabled",S.pointerEnabled(this))
        choose(pointer,"移動反應","cursor_speed",arrayOf("平穩","標準","快速"),S.cursorSpeedIndex(this))
        choose(pointer,"活動範圍","cursor_range",arrayOf("1 倍","2 倍","3 倍","4 倍"),S.range(this))
        choose(pointer,"停留點擊","dwell",arrayOf("1 秒","2 秒","3 秒"),S.dwellIndex(this))
        val system=panel("系統與防誤觸",true,false)
        choose(system,"效能模式","power_mode",arrayOf("省電優先","智慧平衡","反應優先"),S.power(this))
        val powerPanel=panel("省電模式微調",true,false)
        toggle(powerPanel,"啟用自訂辨識間隔","custom_power",S.customPower(this))
        powerPanel.addView(label("未開啟自訂時沿用原本三個預設；數值越大越省運算，但反應變慢。"))
        slider(powerPanel,"手勢辨識間隔","power_active_ms",115,250,S.activeMs(this),"ms")
        slider(powerPanel,"無手待命辨識間隔","power_idle_ms",800,3000,S.idleMs(this),"ms")
        slider(powerPanel,"無手後進入省電等待","power_keep_alive_ms",500,5000,S.keepAliveMs(this),"ms")
        slider(powerPanel,"長時間待命辨識間隔","power_deep_idle_ms",1000,4000,S.deepIdleMs(this),"ms")
        powerPanel.addView(label("只改辨識頻率，不提高相機 FPS；鎖屏一律釋放相機。"))
        toggle(system,"遊戲自動暫停","pause_in_games",S.pauseInGames(this))
        toggle(system,"操作提示動畫","action_feedback_enabled",S.actionFeedback(this))
        toggle(system,"張掌位置與軌跡","palm_position_enabled",S.palmPositionEnabled(this))
        choose(system,"YouTube 播放／暫停","youtube_shorts_mode",arrayOf("自動","畫面單擊","僅媒體鍵"),S.youtubeShortsMode(this))
        system.addView(label("熄屏釋放前鏡頭，解鎖後恢復；設定首頁禁止手勢誤觸。"))
        button(system,"恢復手勢預設值") {
            AlertDialog.Builder(this).setMessage("恢復全部手勢與效能微調？")
                .setPositiveButton("恢復") { _,_ -> S.resetGestureSettings(this); reload(); buildHome() }
                .setNegativeButton("取消",null).show()
        }
        button(system,"版本更新紀錄") { AlertDialog.Builder(this).setTitle("懸浮操作")
            .setMessage(AppReleaseNotes.displayText()).setPositiveButton("完成",null).show() }
        val scroll=ScrollView(this).apply { addView(root) }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars=insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            insets
        }
        setContentView(scroll)
        refresh()
    }
}
