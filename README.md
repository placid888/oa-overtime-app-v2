# OA 加班單（Android）

在 WebView 開 https://oa.tci.com.tw，讀 Google 日曆中標題含「加班」的活動，協助填加班單。送出一律由使用者自己按。

## 目前狀態（第 1 階段：除錯擷取）

已完成：
- 首頁清單：讀日曆（過去 60 天～未來 14 天），可勾選、改班別（早/夜）、假日加班開關、事由（預設「同事請假代班」），修改會保存
- 主旨 `民國年/月/日加班`（月日補零，如 `115/01/05加班`）、時數計算、跨日顯示
- 已送出標記（以日期為單位），可取消標記
- 帳密以 Android Keystore AES-256-GCM 加密保存，不備份
- WebView 登入：自動填帳密（只填 https 的 *.tci.com.tw 框架；欄位無法唯一判定時顯示錯誤不填），驗證碼與登入由使用者操作
- 除錯擷取：所有框架（含跨網域 iframe）的 HTML＋欄位清單存成 zip 並分享；密碼欄 value 屬性已移除

尚未做（等擷取檔確認欄位後）：
- 加班單自動填欄位、簽核路線選擇、頁面不符時的錯誤檢查

## 擷取步驟

1. 首頁 › 「除錯：擷取頁面」
2. 登入後走 My Page › Workflow › Add › 01.人事類 › 05.加班單
3. 在加班單頁按「擷取此頁」，用分享選單傳出 zip
4. 若簽核路線是另開視窗或另一步驟，在那個畫面再擷取一次

檔案也存在手機 `Android/data/tw.oaovertime/files/dumps/`。

## 建置

JDK 用 Android Studio 內建 jbr；AGP 9.4.1 / Gradle 9.6.0。

    set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
    gradlew.bat testDebugUnitTest assembleDebug

APK：`app/build/outputs/apk/debug/app-debug.apk`
