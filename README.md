# 音軌擷取 · MP3（audio-mp3-cutter）

Android App：選擇手機裡的影片或音檔 → 剝離／讀取音軌 → 試聽、設定起迄時間裁切 → 命名後存成 MP3。

- 輸入：系統檔案選擇器，或從相簿／檔案 App「分享」過來（MP4、MOV、MKV、3GP、M4A、AAC、WAV、FLAC、OGG、MP3…，視手機解碼器而定）
- 試聽：播放選取段、從起點、聽結尾 3 秒、循環；點／拖波形移動播放點
- 裁切：滑桿、直接輸入時間（`83.5`、`1:23.4`、`1:02:03.5`）、±0.1 秒微調、「用播放點」設起迄
- 輸出：MP3 CBR 128／192／256／320 kbps，ID3 標題寫入檔名；存到 `音樂/音軌擷取/`，或「另存到其他位置」
- 不需要任何儲存權限

## 下載
每次推到 `main` 會由 GitHub Actions 編譯，APK 放在 Releases 的 `latest`：
https://github.com/567841vic-cmd/audio-mp3-cutter/releases/latest/download/audio-mp3-cutter.apk

## 技術
Kotlin + Jetpack Compose；MediaExtractor + MediaCodec 解碼成 PCM（逐樣本裁切、5.1 降混立體聲）；
MP3 編碼使用 LAME 3.100（NDK／JNI，`app/src/main/cpp/lame`，LGPL，授權見 `LAME-COPYING-LGPL.txt`）。

`signing/audiocutter.jks` 是個人側載用的固定簽章，讓新版能直接覆蓋安裝。
