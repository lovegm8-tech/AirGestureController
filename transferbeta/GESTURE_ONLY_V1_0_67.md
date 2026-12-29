# 懸浮操作 v1.0.67 · 開發分支

基線是已安裝版 v1.0.66（版本代碼 79）的 tag `floating-control-v1.0.66-test`。
本分支只改 `transferbeta` 的純手勢 Android App；保留 package、Accessibility service
component、原簽章及版本歷史。沒有產出或發布 APK。

## 使用方式和標準值

- 張掌：上下滑、向右返回、向左橫滑。標準觸發距離 13%（標準靈敏度）；
  滑動幅度 44%（垂直），橫滑依原始比例換算；返回保留原系統邊緣手勢。
- 張掌→握拳：確認手掌及握拳後單次畫面中央點擊。標準穩定時間 100ms。
  持續握拳等待 500ms 後連點，要求間隔 200ms；實際間隔受辨識及 dispatch 回呼限制。
  鬆手、辨識喪失、切換 App、鎖屏及停止服務均停止新點擊，已送出一次可能完成。
  YouTube 仍維持單次播放／暫停，不連點。
- 食指：標準移動反應、3 倍活動範圍，停留 2 秒點擊。
- 省電：保留原三個預設。自訂預設關閉；啟用後可調整手勢辨識 165ms、
  待命辨識 1550ms、離手後維持活躍 2200ms、長時間待命 2100ms。
  不調高相機 FPS，鎖屏釋放相機。
- 首頁顯示目前狀態；各項開關、目前值和標準值、恢復預設及測試區。
  Nearby、NFC、分享入口、傳檔用服務、截圖抓取、權限及依賴從這個 App 移除。
  歷史版本、其他 Android 模組及 Git 歷史未變更。

## 非 APK 測試

`gradle :app:testDebugUnitTest` 只編譯並執行單元測試，不 assemble、簽章、上傳或發布。
實機仍需之後另經授權產出同簽章 APK，再確認前鏡頭辨識、鎖屏／解鎖、YouTube、
連點與滑動衝突、App 切換和省電設定效果。

### 本次驗證

- Kotlin/JVM 的 retained gesture tests：94 項通過（包含握拳連點、追蹤中斷、切換 App、YouTube 單次、省電自訂）。
- 使用 Android 35 SDK 和專案所列 AndroidX、MediaPipe 依賴 JAR/AAR 的類別檔，獨立 Kotlin 2.1.20 編譯全部 Android 原始碼成功；AAPT2 資源編譯成功。
- 完整 Gradle 單元測試流程在此環境無法解析原有 AGP 8.7.3 plugin，未變更專案 AGP／Kotlin 版本以迴避問題；尚須在正常 Android Gradle 環境確認依賴、Manifest 合併及正式編譯。
- 未產出 APK、未簽章、未合併或觸發 release。
