---
name: phat-trien
description: Kiến thức để sửa và thêm tính năng cho app AutoCar trên màn hình ô tô Android 6 (Kotlin, osmdroid, Bluetooth A2DP/AVRCP/HFP, EQ) - cấu trúc mã, quyết định thiết kế, lỗi đã gặp, cách test và chụp giao diện. Dùng trước khi sửa mã, tìm lỗi bản đồ, chỉ đường, nhạc, YouTube, video, cuộc gọi, EQ, app bị rớt hoặc cập nhật app.
---

# Phát triển AutoCar

Trả lời bằng tiếng Việt. Sửa xong thì chạy test và báo lại; **chỉ build APK, commit và phát hành (skill `phat-hanh`) khi người dùng nói "commit"**.

Có người báo lỗi thì đọc **[loi-da-gap.md](loi-da-gap.md)** trước: triệu chứng, nguyên nhân, cách xử lý và điều gì đã thử mà sai.

## Quyết định người dùng đã chốt

- App chỉ chạy trên **đầu xe Android 6**. **Không làm app cho điện thoại** (Android lẫn iOS), không chiếu màn hình.
- Điện thoại chỉ ghép nối Bluetooth như loa: nhạc phát từ điện thoại, **EQ xử lý trên đầu xe**.
- Cuộc gọi hiện và xử lý ngay trong AutoCar, mặc định **loa và mic của xe**; Cài đặt có mục chuyển cả hai về điện thoại (Bluetooth không tách được), chỉnh loa, mic và Thử mic.
- Nút phát, lùi, tiến ở Trang chính chỉ phát nhạc, **không mở YouTube toàn màn hình**.
- Trang chính hiện **tên đường** khi chưa chọn điểm đến và **biển số** trên hình xe. Biển số chỉ nhập trong Cài đặt: repo công khai nên không ghi biển số thật vào mã, test hay ghi chú.
- Dẫn đường trong app là mặc định; mục "Dẫn đường bằng Google Maps" mở app Google Maps. Không nhúng vào app vì cần khoá dịch vụ có thẻ thanh toán.
- Người dùng dùng **4G**: không đặt DNS riêng, phải chịu được mạng chậm và chập chờn.
- Bản đồ chạy trên đầu xe: vị trí xe với **icon ô tô**, tìm kiếm, chỉ đường. Xe đã cài sẵn Google Maps, nút chuyển sang đó chỉ nằm ở Trang chính (người dùng yêu cầu bỏ nút trong trang Bản đồ).
- Trang chính phải hiện đại, chuyên nghiệp, có hình xe chạy trên tuyến đường.
- **Ban ngày giao diện sáng, ban đêm giao diện tối.** Tự chuyển lúc **18 giờ** (6 giờ sáng về ban ngày) **hoặc khi xe vào hầm**.
- App YouTube được đem qua **toàn bộ**, gom vào **một tab**: có nút tìm kiếm; gợi ý, thịnh hành, playlist xếp **hàng ngang**.
- **EQ và Cài đặt mỗi thứ chỉ có một nơi**, dùng chung cho điện thoại, YouTube và ổ đĩa. Trang Nhạc có nhạc trong ổ đĩa **theo thư mục**.
- **Có cuộc gọi thì nhạc tự dừng, gọi xong tự phát lại**, cả ba nguồn.
- Giao diện sáng: nền xám nhạt, thẻ trắng bo góc, màu nhấn xanh; ban đêm nhấn hổ phách. Cài đặt phải có mục cập nhật dễ thấy.
- Cách tổ chức, script, phát hành làm giống dự án `Y:\Youtube - Android 6`.

## Ràng buộc

- Kotlin, `minSdk 23`, `targetSdk 28` (cài APK trực tiếp). Package `vn.autocar.headunit` không đổi được vì sẽ mất cập nhật.
- `:app` không dùng androidx (chỉ mô-đun `:youtube` dùng); giao diện XML, màu lấy từ `values/theme.xml` (ngày) và `values-night/theme.xml` (đêm), không ghi mã màu thẳng trong layout; chữ tiếng Việt viết thẳng trong mã.
- Người dùng mở dự án bằng Android Studio trên Mac qua cùng thư mục. Không sửa `local.properties`, `.idea`.
- Repo công khai: không ghi secret, khoá ký hay email vào mã, README hoặc commit.

## Bẫy của Android 6, đừng làm lại

- Bản 1.2 trở về trước **văng ngay khi mở trên xe thật** dù mọi test đều đạt: Robolectric không nạp thư viện gốc, không có
  Bluetooth, EQ, GPS thật. Việc phụ thuộc phần cứng lúc khởi động phải bọc trong `attempt`; không nạp Conscrypt trên luồng chính.
  Lỗi còn lại hiện ở `CrashActivity`, nhờ người dùng chụp lại.
- **OSRM chỉ nhận TLS 1.3**, Android 6 tối đa TLS 1.2: `secureClient` dùng OkHttp + Conscrypt. osmdroid tải ảnh bằng
  `HttpsURLConnection` (TLS 1.2), nên CA được đặt qua `setDefaultSSLSocketFactory` trước khi tạo ảnh đầu tiên.
- Kho CA cũ: app kèm CA trong `assets/certs` (ISRG X1/X2/YE/YR, GlobalSign R46, USERTrust). Máy chủ đổi CA thì thêm vào đây.
  `network_security_config` không có tác dụng dưới Android 7.
- Lệch đường: `Navigator` không được xin tuyến chồng khi đang `busy` (từng làm mất tuyến sắp về khi 4G chậm); `lost` ẩn chỉ dẫn cũ; OSRM nhận `bearings` nhưng có thể chọn hẻm cách xe 100 m.
- Tên đường ở Home: OSRM `nearest`, dự phòng Nominatim `zoom=16` (17 lẫn cầu đi bộ). Thêm hàm vào `MapSource` thì không đặt mặc định, để lớp bọc trong `Core` không bị quên.
- Nominatim cấm gợi ý khi đang gõ: chỉ tìm khi người dùng bấm Tìm. User-Agent phải nhận diện app.
- Bluetooth phía xe (`A2DP_SINK` 11, `AVRCP_CONTROLLER` 12, `HEADSET_CLIENT` 16) là API ẩn: gọi qua reflection, được
  phép thất bại. `hiddenBluetoothApisExistOnAndroid6` kiểm chữ ký với framework 6.0.1.
- **Android 6 gốc không gửi tên bài** (`TRACK_EVENT` có từ Android 7): chỉ biết đang phát/dừng qua A2DP
  `PLAYING_STATE_CHANGED`. Vẫn nghe `TRACK_EVENT` cho firmware được hãng bổ sung.
- Khi người dùng chọn nghe nói trên điện thoại: khi kênh SCO mở thì gọi `disconnectAudio()`, giữ HFP để vẫn hiện người gọi. Đừng ngắt cả HFP.
- Người dùng cần EQ chỉnh được **nhạc phát từ điện thoại**. `Core.watchSound` theo dõi `isMusicActive`: có tiếng thì gắn lại EQ
  nếu đã mất; so với trạng thái phát của A2DP để báo nhạc có đi qua Android không (`EqPath`).
- EQ gắn session 0. Đầu xe giải mã Bluetooth bằng chip riêng thì EQ không tác động; trang Cài đặt có mục kiểm tra.
- `MediaSession` chỉ bật khi điều khiển được điện thoại, nếu không sẽ giành phím vô lăng của app Bluetooth gốc.
- osmdroid quay marker ngược chiều kim đồng hồ: `rotation = -bearing`.

## Cảnh lái xe (`DriveView`)

`Route.ahead()` trả về hình dạng đường quanh xe theo mét (sang phải, về trước), `DriveView` chiếu phối cảnh. Dữ liệu là
thật: đường uốn theo tuyến, vạch kẻ theo tốc độ GPS và nội suy giữa hai lần báo vị trí. Ngoài tuyến quá 60 m thì vẽ đường thẳng.

## Giao diện Trang chính (làm lại 24/12/2026)

- Tên đường và chỉ đường là một tấm biển phố Việt Nam: `drawable/plate`, nền xanh, viền trắng, chữ `sans-serif-condensed` đậm. Đang dẫn đường
  thì dòng đầu là số mét, 36sp.
- `cluster` là cụm đồng hồ tối cả ngày lẫn đêm, chữ trắng.
- Cột phải là một mặt phẳng liền, không lồng hộp. Bấm phát/lùi/tiến không mở toàn màn hình; chế độ video thì chạm ảnh bìa mới mở
  (người dùng đã từ chối video nhỏ trong Trang chính, đừng làm lại).
- Nhạc ổ đĩa và điện thoại hiện cột nhạc (`BarsView`, Trang chính và trang Nhạc). Ổ đĩa: `Spectrum` tính trong `EqAudioProcessor`, trễ theo bộ đệm
  loa. Điện thoại: mặc định MÔ PHỎNG; `Core.realBars` (tắt sẵn) mới gắn `Visualizer` vào session 0, vì session 0 từng bị nghi làm nhạc ù rồi dừng.
- Cỡ chữ theo `values` và `values-w780dp-h460dp`; xem đủ 1024x600, 800x480 và 1024x600 hdpi, vì cụm đồng hồ dễ che xe ở màn hình nhỏ.

## Nơi đã lưu, đi tiếp, hạ nhạc, thời tiết (24/12/2026)

- `Navigator` giữ trong prefs `nav`: `saved_Nhà`, `saved_Cơ quan`, `pins`, và `trip` (chuyến đang dẫn, xoá khi dừng hoặc tới nơi). Khởi động lại còn `trip`
  dưới 12 giờ thì `pending` khác null: Trang chính hỏi, bỏ sau 10 phút hoặc khi đã ở sát điểm đến. Hàng nút ở `MapScreen.renderPlaces`.
- Hạ nhạc lúc đọc chỉ đường bằng `NowPlaying.duck` (âm lượng của trình phát). KHÔNG xin audio focus: đầu xe TS mất focus là dừng nhạc điện thoại.
- `WeatherWatch`: Open-Meteo, 30 phút một lần hoặc khi đi quá 20 km, vị trí làm tròn 0,1 độ. Nằm cùng chỗ với giờ đến nên đang dẫn đường thì ẩn.
- Đã cân nhắc và bỏ: nhớ chỗ đỗ xe (đầu xe nằm trong xe nên vô ích), tìm cây xăng quanh đây (dữ liệu OpenStreetMap thiếu), đọc tin nhắn (cần app trên điện thoại).

## Giờ GPS, đồng hồ sai và YouTube

- `NetworkTime.feed(utcMillis)` nạp giờ UTC từ vệ tinh; `Core.gps.onLocationChanged` gọi nó mỗi lần bắt sóng (chỉ `GPS_PROVIDER` nên giờ là giờ vệ tinh thật, không phải giờ máy). `NetworkTime.known()` trả giờ chuẩn đã có (mạng hoặc GPS) hoặc -1.
- Nhờ đó `ClockTrustManager` (dùng `NetworkTime::require`) kiểm được chứng chỉ TLS cả khi mạng chặn NTP → **tải YouTube chạy dù đồng hồ máy sai, không cần root**. Cả hai đường phát (`YoutubeHls`, `YoutubeDataSource`) đều qua `HttpDownloader.CLIENT` nên đều được lợi.
- `Core.trueTimeMillis()` = `NetworkTime.known()` nếu có, không thì giờ máy. `MainActivity` hiện đồng hồ/ETA và `night()` dùng giờ này.
- `ClockCheck` mạng hỏng thì lấy `NetworkTime.known()` (GPS) rồi mới chỉnh đồng hồ bằng root. Ghi giờ vào đồng hồ hệ thống vẫn cần root (Android cấm app thường đổi giờ) — nhưng để YouTube chạy thì không cần.

## Ứng dụng dẫn đường (`NavApp`)

- `Navigator.navApp` = IN_APP / GOOGLE / NAVITEL (prefs `nav_app`). Cài Navitel thì mặc định Navitel; giữ lựa chọn `google` cũ nếu người dùng từng bật.
- `MapScreen.navigate` giao điểm đến cho app ngoài: Google `google.navigation:q=lat,lon&mode=d`, Navitel `google.navigation:ll=lat,lon`, cùng gói `com.navitel`/Google. Nhận điểm đến lỗi thì chỉ mở app.
- Navitel tự cảnh báo tốc độ và chạy ngoại tuyến, nên không cần dựng lại cảnh báo tốc độ trong app (đã gỡ vì dữ liệu OSM thiếu). Nút Maps ở Trang chính luôn là Google Maps.

## Playlist YouTube báo lỗi

- `GoogleAccount.ApiException` hiện lý do của Google. Đổi client id sang dự án khác thì phải bật YouTube Data API v3 ở dự án đó,
  và người dùng phải đăng nhập lại, đánh dấu ô cho phép xem YouTube.

## Ngày, đêm và hầm (`DayNight.kt`)

`MainActivity.attachBaseContext` chọn bộ màu, nhịp mỗi giây gọi `recreate()` khi `Core.night()` đổi. `TunnelDetector` giữ
trạng thái qua `recreate()` (vì lúc đó GPS được đăng ký lại), nếu không màn hình sẽ nhấp nháy trong hầm. Android không có
tín hiệu "trong hầm": dùng cảm biến ánh sáng, hoặc mất GPS quá 4 giây khi đang chạy trên 18 km/h.

## Tab YouTube (mô-đun `:youtube`, package `com.nhaceq.app`)

- Chép từ `Y:\Youtube - Android 6` (dự án đó chỉ để tham khảo, không sửa). Tài nguyên có tiền tố `yt_` vì tài nguyên của `:app`
  đè lên tài nguyên cùng tên của thư viện; id trong `yt_page.xml` cũng vậy vì nằm chung cây view với các trang khác.
- `YoutubePage` nằm trong Activity thường: tự bọc theme Material, phải dùng `android:src`/`android:tint` chứ không phải
  `app:srcCompat`/`app:tint`. Tạo khi mở tab lần đầu để không làm nặng lúc khởi động.
- Tên bài và ca sĩ đang phát dùng `SlideText`: dài quá chỗ thì chạy qua chạy lại, không cắt "...". Chỗ hiện tên bài mới cũng dùng nó.
- Từ khoá đã tìm lưu ở `TrackStore.searches` (50 mục, tìm không cần dấu), hiện khi ô tìm kiếm đang được chọn (`YoutubePage.renderSearches`).
- `YoutubeModel` sống theo tiến trình để `recreate()` ngày/đêm không tải lại danh sách. Màn hình riêng (đang phát, EQ, cài đặt)
  theo `YoutubePage.setNight`; màn hình video luôn tối.
- Cấu hình EQ duy nhất là `EqStore`. Trình phát trong app tự xử lý; `EqEngine` áp cùng cấu hình lên session 0 và tự tắt khi
  trình phát đang chạy (`playerActive`), nếu không sẽ bị chỉnh hai lần. Nút EQ/Cài đặt trong YouTube gọi `AppScreens.open`.
- Nhạc ổ đĩa dùng `Track` có id `file://`, phát bằng `PlayerService`; ổ USB thường không có trong MediaStore nên `MusicLibrary` tự duyệt thư mục.
- Cuộc gọi do app Bluetooth gốc xử lý thì chỉ nhận ra qua `AudioManager.mode`. Điện thoại hay tự phát lại nên chờ 3 giây rồi mới ra lệnh.
- Danh sách YouTube: `YoutubeModel` thử lại nhanh 2 lần, sau đó báo lỗi nhưng vẫn tự thử lại; làm mới thì giữ danh sách cũ. Gợi ý lấy từ Mix vì
  trang xem video hay bị YouTube chặn ("not a bot"). `System.nanoTime` đứng yên khi máy ngủ, nên lỗi 401 phải xin mã mới trước khi coi là bị đăng xuất.
- YouTube chặn lấy luồng theo IP (`SignInConfirmNotBotException`): không tìm cách lách, `PlayerConnection` mở `EmbedPlayer` ở ô ảnh bìa của `MainActivity` (người dùng
  không muốn bật toàn màn hình khi bấm nút ở Trang chính), hoặc `EmbedActivity` khi đang ở màn hình video (IFrame API chính thức,
  `assets/yt_embed.html`). Hàng đợi vẫn ở `PlayerService`; tiếng của WebView chỉnh bằng EQ hệ thống (`NowPlaying.usesSystemEq`).
- GitHub API giới hạn 60 lần/giờ theo IP: `Updater.latestFromPage` là đường dự phòng, nên APK phải luôn tên `AutoCar-<bản>.apk`, tag `v<bản>`.
- Video trên đầu xe yếu: hình và tiếng dùng chung một lần giải mã (`Youtube.streams` có khoá), mặc định 360p H.264 30 hình/giây,
  `SmoothVideo` tự hạ độ nét khi rớt hình hoặc phải chờ mạng.
- **Lỗi văng khi mở app trên xe thật (tới bản 1.3)**: `map.overlays.sortBy` ném `UnsupportedOperationException` trên Android 6 vì đó là
  `CopyOnWriteArrayList`. Robolectric dùng `java.util` của JDK máy tính nên KHÔNG lộ lỗi kiểu này. Đầu xe: MT3561 (TS356X), Android 6.0 userdebug, arm64.
- **Tiếng cuộc gọi**: mặc định ra loa và mic của xe (người dùng muốn nghe trên loa xe). HFP không tách được loa xe với mic điện thoại. Android 6: `connectAudio()`/`disconnectAudio()` không tham số.
- **Đầu xe của người dùng là TS** (`com.ts.MainUI`, app "bluetouch", chạy ngầm và tự sống lại sau khi buộc dừng). Đọc mã của hãng (APK trong `/system` app nào cũng đọc được; công cụ chép và ghi báo cáo đã gỡ ở 1.3.6, xem 1.3.5 nếu cần lại): `BtExe.timerCall` cứ 3 giây gửi PAUSE nếu điện thoại đang phát mà `Iop.GetWorkMode() != 5`. Broadcast `net.easyconn.a2dp.acquire` đưa đầu xe vào chế độ 5 và giành audio focus; mất focus thì hãng tự về chế độ 0 và dừng nhạc điện thoại. Xem `TsCar`. Người dùng muốn cuộc gọi hiện và xử lý ngay trong AutoCar; cửa sổ gọi nhỏ của hãng vẫn có thể hiện, không tắt được. Độ nhạy mic: `MicGain`, byte 92 (0..15) của `AudioSystem.get/setEmParameter` 1444 byte, theo `Evc.SetMicDigitalEnhance` của hãng. Âm lượng cuộc gọi: broadcast `forfan.intent.action.VOLUMEUP/VOLUMEDN` (đang gọi thì hãng chỉnh mức riêng của cuộc gọi). Kênh A2DP mở (`SINK_PLAYING` 10) chưa chắc là nhạc: tiếng khóa màn hình cũng mở. Đang phát nhạc trong app thì chỉ gửi ACQUIRE khi AVRCP báo đang phát, vì ACQUIRE giành audio focus và dừng nhạc trong app. Tên bài: broadcast `com.autochips.bluetooth.avrcpct.profile.*`.
- WebView trên xe là Chrome 44; chưa rõ trình phát nhúng YouTube có chạy được trên đó không.
- **EQ session 0 mặc định tắt** (`Core.systemEq`, mục trong Cài đặt), bật rồi mà EQ phẳng cũng không gắn: người dùng báo nhạc iPhone ù rồi dừng sau 3 giây (1.3.2, ảnh cho thấy EQ vẫn đang gắn và app không gửi lệnh dừng; chưa chứng minh nguyên nhân). Không gửi PAUSE cho điện thoại khi `audio.mode` đổi. Nhật ký chung là `Diag` (Bluetooth và YouTube), hiện ở Kiểm tra đầu xe; giữ lại tới khi sửa xong lỗi phát YouTube. App không đặt DNS riêng.
- `NowPlaying` nối trình phát với `Core`: Trang chính và phím điều khiển bên phát sau cùng; có cuộc gọi thì dừng rồi phát tiếp.
- Chạm gợi ý hoặc kết quả tìm: phát bài đó rồi tới bài liên quan (Mix). Hàng khác: phát theo danh sách.
- YouTube: tải theo khúc 1 MB; lỗi 403 thì xin địa chỉ khác, có nghỉ; "Got HTML document" thử lại một lần. Hỏng hẳn thì nâng
  NewPipeExtractor trước. Thư viện này kéo theo Kotlin mới: plugin Kotlin trong `build.gradle.kts` phải cùng bản, nếu không
  `:app` báo "Incompatible classes". Cả hai mô-đun phải để Java 17, nếu không đóng gói lỗi "Record desugaring" dù test vẫn đạt.
  Chạy `-Plive` nhiều lần liền có thể bị YouTube tạm chặn IP ("Sign in to confirm that you're not a bot"). Không bật minify (Rhino).
- `oauth.properties` (Google, loại TV) không commit, không in ra; mã được đóng vào APK. Đổi `ClockTrustManager` thì nhớ bản đồ
  cũng dùng nó.
- Test phải gắn `PlayerService` thật và huỷ ở cuối; singleton phải đặt lại giữa các test.

## Test

- `.\tools\build.ps1` chép sang `%LOCALAPPDATA%\AutoCar-build` rồi build vì ổ mạng chậm; nhật ký ở `build.log` trong đó.
  Không chạy hai lượt cùng lúc. Đang sửa thì chạy riêng: `.\tools\build.ps1 testDebugUnitTest --tests '*LogicTest*'`.
- `LiveTest` (`-Plive`) gọi máy chủ thật và chỉ tin CA kèm trong app.
- Classpath của unit test phải loại `conscrypt-android`, nếu không Robolectric báo thiếu `conscrypt_jni`.
- Máy này không chạy được máy ảo Android và Git Bash hỏng: dùng PowerShell. Đừng đặt hàm PowerShell trùng alias (`R`, `Sl`).
- Chưa kiểm được bằng test, phải thử trên xe: tiếng ra loa, EQ với nhạc Bluetooth, mic cuộc gọi, GPS, HTTPS trên máy thật,
  phím vô lăng, bước cài cập nhật.

## Chụp giao diện

Đầu xe thật có thể chỉ rộng khoảng 640-800 dp (nút ở Trang chính từng bị đè nhau): kích thước lấy từ `dimens.xml` và
`values-w780dp-h460dp`, có test `controlsFit*` và ảnh `shot-small-*`.

Chép `ShotTest.kt` cạnh tệp này vào `app/src/test/kotlin/vn/autocar/headunit/`, chạy
`.\tools\build.ps1 testDebugUnitTest --tests '*ShotTest*'`, xem `%LOCALAPPDATA%\AutoCar-build\app\build\shot-*.png`, rồi
**xoá khỏi dự án** (không commit). Đổi Trang chính thì thay `docs/home.png` và `docs/home-night.png` bằng `shot-day-home-drive.png`, `shot-night-home-drive.png`.
## YouTube phát bằng HLS (từ 1.3.10)
- `YoutubeHls` là đường chính. `YoutubeDataSource` (tải theo khúc) chỉ dự phòng và để tải về: đo 23/12/2026 có 11/36 địa chỉ bị 403 sau 1 MB đầu, HLS 0/122 đoạn lỗi.
- `Rescue`: lỗi hoặc quay vòng quá 40 giây thì xin địa chỉ mới rồi lần lượt đổi IPv4/IPv6, đổi cách tải, đổi lại IPv4/IPv6, tối đa 3 lần rồi dừng và báo. `Youtube.patiently`: bị đòi xác nhận robot thì thử lại 4 lần rồi mới mở trình phát nhúng.
- Kiểm tra với YouTube thật: `:youtube:testDebugUnitTest -Plive`. Chạy trước mỗi lần phát hành.
- Rời video (từ 1.3.11): `PlayerScreen.onPause` tắt hình qua `NowPlaying.showVideo` TRƯỚC khi gỡ khung hình; `SafeVideoRenderer` đóng hẳn bộ giải mã trên Android 6. Đây là cách sửa lỗi rớt app khi bấm Back; người dùng báo đã hoạt động trên xe (23/12/2026). `Diag.keep` giữ nhật ký qua lần sập.
