# AutoCar

App cho màn hình ô tô chạy **Android 6.0** trở lên: bản đồ có vị trí xe, nhạc và cuộc gọi từ điện thoại qua Bluetooth,
chỉnh âm (EQ) ngay trên đầu xe. Dùng được với điện thoại Android và iPhone, **không cần cài app trên điện thoại**.

<img src="docs/home.png" alt="Trang chính ban ngày" width="420"> <img src="docs/home-night.png" alt="Trang chính ban đêm" width="420">

## Cài đặt

1. Tải tệp APK mới nhất ở trang [Releases](https://github.com/nguyenvanhoadn89/AutoCar/releases/latest).
2. Mở tệp trên màn hình xe và cho phép cài từ "Nguồn không xác định".
3. Ghép nối điện thoại bằng Bluetooth như với loa bình thường.
4. Bản đồ cần Internet: cho xe vào Wi-Fi hoặc điểm phát sóng của điện thoại.

App tự báo khi có bản mới, hoặc bấm **Cài đặt > Kiểm tra cập nhật**. Đầu xe đã root thì cài thẳng, không cần bấm xác nhận.

## Tính năng

- **Trang chính**: cảnh ô tô chạy trên con đường uốn theo tuyến thật phía trước, tốc độ GPS, chỗ rẽ tiếp theo, giờ đến, nhạc; tên đường đang đi khi chưa chọn điểm đến; biển số trên hình xe nhập trong Cài đặt
- **Cột nhạc**: nhạc trong ổ đĩa và nhạc Bluetooth có cột nhảy theo nhạc ở Trang chính và trang Nhạc
- **Bấm Phát khi chưa phát gì** ở Trang chính: chọn nguồn Thẻ nhớ / YouTube / Bluetooth, mở bài nghe gần nhất của nguồn đó (chưa có bài thì mở màn hình nguồn)
- **Bản đồ**: vị trí xe với biểu tượng ô tô, tìm địa điểm, nhấn giữ để chọn điểm, chỉ đường từng chỗ rẽ, tự tìm lại
  đường khi đi lệch, xoay theo hướng xe, giọng đọc nếu máy có bộ đọc tiếng Việt
- **Nhà, Cơ quan và nơi đã ghim**: chọn một điểm rồi bấm Lưu, lần sau chạm một lần là chỉ đường; nhấn giữ nút để xoá
- **Đi tiếp chuyến dở**: tắt máy khi đang dẫn đường, nổ máy lại thì Trang chính hỏi có đi tiếp không
- **Nhạc nhỏ lại khi đọc chỉ đường** (YouTube và nhạc trong ổ đĩa; nhạc Bluetooth giữ nguyên)
- **Thời tiết** ở Trang chính: nhiệt độ, trời và khả năng mưa vài giờ tới; tắt được trong Cài đặt
- **Chọn ứng dụng dẫn đường** trong Cài đặt: **OpenStreetMap** (bản đồ trong app), **Navitel** (ngoại tuyến, bản đồ Việt Nam, tự cảnh báo tốc độ) hoặc **Google Maps**. Chọn Navitel hay Google Maps thì bấm Dẫn đường sẽ mở app đó kèm điểm đến
- **Google Maps**: nút Maps ở Trang chính luôn mở app Google Maps đã cài trên xe, kèm điểm đến nếu đã chọn
- **Nhạc từ điện thoại**: phát, dừng, chuyển bài, dùng được phím trên vô lăng; hiện tên bài nếu firmware của xe hỗ trợ
- **Nhạc trong ổ đĩa**: bộ nhớ trong, thẻ nhớ và ổ USB, xếp theo từng thư mục
- **EQ dùng chung** cho YouTube, ổ đĩa và nhạc điện thoại (nhạc điện thoại phải bật thêm trong Cài đặt, vì có đầu xe bị ù): 10 băng tần, 12 mẫu có sẵn (Bolero, Pop, Rock, EDM...), bass,
  treble, khuếch đại, âm vòm; trang EQ báo rõ nhạc có đang đi qua EQ hay không
- **Có cuộc gọi thì nhạc tự dừng, gọi xong tự phát lại**, dù đang nghe Bluetooth, ổ đĩa hay YouTube
- **YouTube**: gợi ý, thịnh hành, playlist, nghe gần đây và yêu thích theo hàng ngang; nút tìm kiếm; nghe nhạc hoặc xem video
  toàn màn hình, tự nối bài liên quan, hàng đợi, dùng EQ chung, tải MP3 hoặc M4A, đăng nhập Google để nghe playlist của
  mình
- **Tự chỉnh giờ**: đầu xe sai giờ vẫn vào mạng được; máy đã root thì app chỉnh lại đồng hồ
- **Điện thoại**: hiện người gọi, nghe, từ chối, quay số. Mặc định nghe và nói qua **loa, mic của xe**; trong
  Cài đặt có thể chuyển cả nghe lẫn nói về điện thoại (Bluetooth không cho tách loa xe với mic điện thoại)
- **Ban ngày sáng, ban đêm tối**: tự chuyển lúc 18 giờ và 6 giờ, và khi xe vào hầm (nhờ cảm biến ánh sáng nếu đầu xe có,
  hoặc khi đang chạy thì mất GPS); có nút chọn tay ở Trang chính
- Gọi Google Assistant hoặc Siri, tự mở khi nổ máy

## Phụ thuộc vào đầu xe

Vai trò "phía xe" của Bluetooth do hãng đầu xe quyết định. Mục **Cài đặt > Kiểm tra đầu xe** cho biết máy có gì:

- Đầu xe dùng module Bluetooth riêng thì nhạc và cuộc gọi vẫn nằm trong app Bluetooth gốc, và EQ có thể không tác động
  vì âm thanh không đi qua Android.
- Muốn nghe gọi trên điện thoại mà tiếng vẫn sang xe thì tắt mục **Cuộc gọi** của xe trong cài đặt Bluetooth trên điện thoại.
- Đầu xe TS (`com.ts.MainUI`): AutoCar tự báo đầu xe chuyển sang chế độ nhạc Bluetooth để nhạc điện thoại không bị ngắt. Màn hình
  cuộc gọi và Cài đặt có nút **Mic −/+** để chỉnh độ nhạy mic của xe, nút **Thử mic** thu 5 giây rồi phát lại; **Loa −/+** chỉnh riêng âm lượng cuộc gọi (chỉnh trong Cài đặt thì áp dụng từ cuộc gọi tới).
- Mục này cũng có nhật ký gần nhất của Bluetooth và YouTube, hữu ích khi nhạc tự dừng, và hai nút Reset ứng dụng (xoá dữ liệu app) và Khởi động lại đầu xe (cần quyền root).
- Nút **Quét radio** đọc app radio gốc của xe và ghi ra các lệnh nó dùng, để chuẩn bị thêm nghe FM ngay trong app.

Muốn đổi mũi tên trong Google Maps thành ô tô: khi đang dẫn đường, chạm vào mũi tên rồi chọn hình xe.

YouTube đôi khi chặn một số mạng ("Sign in to confirm you're not a bot") hoặc chặn luồng phát (máy chủ nhạc trả HTTP 403).
Khi phát trực tiếp đã hết cách, app chuyển sang trình phát nhúng chính thức của YouTube, nằm ngay ở ô ảnh bìa: cần Android
System WebView đủ mới, chỉ phát khi AutoCar đang mở trên màn hình, và không tải được MP3/M4A.

## Quyền riêng tư

Từ khoá tìm kiếm, vị trí xe (kể cả khi chưa chọn điểm đến, để hiện tên đường) và điểm đến được gửi tới các máy chủ dữ liệu OpenStreetMap (Nominatim, OSRM) để tìm địa điểm và
đường đi. Thời tiết lấy từ [Open-Meteo](https://open-meteo.com), chỉ gửi vị trí làm tròn khoảng 10 km. Tab YouTube gọi thẳng YouTube và Google, chỉ xin quyền xem playlist. App không có máy chủ riêng và không thu thập gì khác.

## Build

Cần JDK 17 và Android SDK 36 (đường dẫn SDK đặt trong `local.properties`).

    .\gradlew.bat assembleRelease            # APK ở app/build/outputs/apk/release
    .\gradlew.bat testDebugUnitTest          # test không cần mạng
    .\gradlew.bat testDebugUnitTest -Plive   # thêm test gọi máy chủ bản đồ, YouTube và GitHub thật

## Đăng nhập Google khi tự build

Bản APK ở trang Releases đã có sẵn phần này. Nếu tự build, cần tạo mã OAuth riêng (miễn phí):

1. Vào https://console.cloud.google.com, tạo một dự án mới.
2. **APIs & Services > Library**: tìm và bật **YouTube Data API v3**.
3. **Google Auth Platform** (OAuth consent screen): chọn loại **External**, điền tên app và email. Ở mục
   **Audience**, bấm **Publish app**. Nếu để trạng thái Testing, cứ 7 ngày phải đăng nhập lại.
4. **Clients > Create client**: chọn loại **TVs and Limited Input devices**.
5. Tạo tệp `oauth.properties` ở thư mục gốc rồi build lại:

       clientId=...
       clientSecret=...

Khi đăng nhập, Google có thể cảnh báo app chưa được xác minh. Nếu dùng mã của chính bạn thì có thể bấm
**Advanced** để tiếp tục. App chỉ xin quyền xem (`youtube.readonly`). API không cho đọc lịch sử xem hay danh
sách gợi ý cá nhân.

## Phát hành bản cập nhật

1. Tăng `versionCode` và `versionName` trong `app/build.gradle.kts`.
2. `.\tools\build.ps1 testDebugUnitTest assembleRelease` để test và tạo APK ở thư mục gốc.
3. `git add -A`, chạy `.\tools\check-secrets.ps1`, rồi commit và push.
4. `.\tools\release.ps1 -NotesFile ghi-chu.txt` để đăng APK lên GitHub Releases.

Bản mới phải ký cùng khoá với bản đang cài, nên hãy sao lưu `keystore.properties` và tệp `.jks`. Hai tệp này và
`oauth.properties` không được đưa lên GitHub.

## Cấu trúc

| Tệp trong `app/src/main/kotlin/vn/autocar/headunit` | Vai trò |
| --- | --- |
| `MainActivity.kt`, `DriveView.kt` | Các trang; cảnh lái xe ở Trang chính |
| `MapScreen.kt`, `Navigator.kt`, `Route.kt`, `MapService.kt` | Bản đồ, dẫn đường, tuyến, máy chủ bản đồ và HTTPS |
| `DayNight.kt` | Chế độ ngày, đêm và nhận biết xe vào hầm |
| `PhoneLink.kt` | Nhạc và cuộc gọi qua Bluetooth |
| `EqEngine.kt`, `EqCurve.kt`, `EqView.kt` | Chỉnh âm, cấu hình nằm ở `EqStore` của mô-đun `youtube` |
| `MusicLibrary.kt`, `MusicScreen.kt` | Nhạc trong ổ đĩa theo thư mục |
| `Update.kt` | Tự cập nhật từ GitHub |

Tab YouTube nằm ở mô-đun `youtube` (Java, package `com.nhaceq.app`): `YoutubePage` và `YoutubeModel` là trang trong tab,
`PlayerService` phát nền (cả nhạc trong ổ đĩa), `NowPlaying` nối với Trang chính. Biểu tượng app vẽ bằng `tools/draw-icon.ps1`.

## Giấy phép

Tab YouTube dùng NewPipeExtractor (GPLv3) và jump3r (LGPL): phân phối app thì phải kèm mã nguồn, là kho này.

Dữ liệu bản đồ © những người đóng góp OpenStreetMap.

## Tác giả

Mr Hòa – nguyenvanhoa.dn89@gmail.com