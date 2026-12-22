# AutoCar

App cho màn hình ô tô chạy **Android 6.0** trở lên: bản đồ có vị trí xe, nhạc và cuộc gọi từ điện thoại qua Bluetooth,
chỉnh âm (EQ) ngay trên đầu xe. Dùng được với điện thoại Android và iPhone, **không cần cài app trên điện thoại**.

<img src="docs/home.png" alt="Trang chính ban ngày" width="420"> <img src="docs/home-night.png" alt="Trang chính ban đêm" width="420">

## Cài đặt

1. Tải tệp APK mới nhất ở trang [Releases](https://github.com/nguyenvanhoadn89/AutoCar/releases/latest).
2. Mở tệp trên màn hình xe và cho phép cài từ "Nguồn không xác định".
3. Ghép nối điện thoại bằng Bluetooth như với loa bình thường.
4. Bản đồ cần Internet: cho xe vào Wi-Fi hoặc điểm phát sóng của điện thoại.

App tự báo khi có bản mới. Đầu xe đã root thì cài thẳng, không cần bấm xác nhận.

## Tính năng

- **Trang chính**: cảnh ô tô chạy trên con đường uốn theo tuyến thật phía trước, tốc độ GPS, chỗ rẽ tiếp theo, giờ đến, nhạc
- **Bản đồ**: vị trí xe với biểu tượng ô tô, tìm địa điểm, nhấn giữ để chọn điểm, chỉ đường từng chỗ rẽ, tự tìm lại
  đường khi đi lệch, xoay theo hướng xe, giọng đọc nếu máy có bộ đọc tiếng Việt
- **Google Maps**: chuyển điểm đến sang app Google Maps đã cài trên xe bằng một nút bấm
- **Nhạc**: phát từ điện thoại; phát, dừng, chuyển bài, dùng được phím trên vô lăng; hiện tên bài nếu firmware của xe hỗ trợ
- **EQ**: chỉnh nhạc phát từ điện thoại theo từng băng tần, mẫu có sẵn (Bolero, Pop, Rock, EDM...), bass, âm vòm;
  trang EQ báo rõ nhạc có đang đi qua EQ hay không
- **Điện thoại**: hiện người gọi, nghe, từ chối, quay số. Âm thanh cuộc gọi được trả về điện thoại để dùng **mic của điện thoại**
- **Ban ngày sáng, ban đêm tối**: tự chuyển lúc 18 giờ và 6 giờ, và khi xe vào hầm (nhờ cảm biến ánh sáng nếu đầu xe có,
  hoặc khi đang chạy thì mất GPS); có nút chọn tay ở Trang chính
- Gọi Google Assistant hoặc Siri, tự mở khi nổ máy

## Phụ thuộc vào đầu xe

Vai trò "phía xe" của Bluetooth do hãng đầu xe quyết định. Mục **Cài đặt > Kiểm tra đầu xe** cho biết máy có gì:

- Đầu xe dùng module Bluetooth riêng thì nhạc và cuộc gọi vẫn nằm trong app Bluetooth gốc, và EQ có thể không tác động
  vì âm thanh không đi qua Android.
- Nếu tiếng cuộc gọi vẫn sang xe, tắt mục **Cuộc gọi** của xe trong cài đặt Bluetooth trên điện thoại.

Muốn đổi mũi tên trong Google Maps thành ô tô: khi đang dẫn đường, chạm vào mũi tên rồi chọn hình xe.

## Quyền riêng tư

Từ khoá tìm kiếm, vị trí xe và điểm đến được gửi tới các máy chủ OpenStreetMap (Nominatim, OSRM) để tìm địa điểm và
đường đi. App không có máy chủ riêng và không thu thập gì khác.

## Build

Cần JDK 17 và Android SDK 36 (đường dẫn SDK đặt trong `local.properties`).

    .\gradlew.bat assembleRelease            # APK ở app/build/outputs/apk/release
    .\gradlew.bat testDebugUnitTest          # test không cần mạng
    .\gradlew.bat testDebugUnitTest -Plive   # thêm test gọi máy chủ bản đồ và GitHub thật

## Phát hành bản cập nhật

1. Tăng `versionCode` và `versionName` trong `app/build.gradle.kts`.
2. `.\tools\build.ps1 testDebugUnitTest assembleRelease` để test và tạo APK ở thư mục gốc.
3. `git add -A`, chạy `.\tools\check-secrets.ps1`, rồi commit và push.
4. `.\tools\release.ps1 -NotesFile ghi-chu.txt` để đăng APK lên GitHub Releases.

Bản mới phải ký cùng khoá với bản đang cài, nên hãy sao lưu `keystore.properties` và tệp `.jks`. Hai tệp này không được
đưa lên GitHub.

## Cấu trúc

| Tệp trong `app/src/main/kotlin/vn/autocar/headunit` | Vai trò |
| --- | --- |
| `MainActivity.kt`, `DriveView.kt` | Các trang; cảnh lái xe ở Trang chính |
| `MapScreen.kt`, `Navigator.kt`, `Route.kt`, `MapService.kt` | Bản đồ, dẫn đường, tuyến, máy chủ bản đồ và HTTPS |
| `DayNight.kt` | Chế độ ngày, đêm và nhận biết xe vào hầm |
| `PhoneLink.kt` | Nhạc và cuộc gọi qua Bluetooth |
| `EqEngine.kt`, `EqPreset.kt`, `EqView.kt` | Chỉnh âm |
| `Update.kt` | Tự cập nhật từ GitHub |

Dữ liệu bản đồ © những người đóng góp OpenStreetMap.

## Tác giả

Mr Hòa