# Lỗi đã gặp và cách xử lý

"Đã xác nhận" nghĩa là người dùng báo đã chạy trên xe. Test đạt không đồng nghĩa với chạy được trên xe.

## App bị văng

| Triệu chứng | Nguyên nhân | Xử lý | Trạng thái |
|---|---|---|---|
| Mở app là văng (tới 1.3) | `map.overlays.sortBy`: `CopyOnWriteArrayList` trên Android 6 không sắp xếp được | Thêm, bớt lớp vẽ theo thứ tự, không sắp xếp | Có ảnh màn hình lỗi làm bằng chứng |
| Xem video toàn màn hình, bấm Back là rớt, không có báo lỗi | Khả năng cao: gỡ khung hình khi bộ giải mã còn chạy, Media3 chuyển nó sang khung hình giả, chip MediaTek đời này lỗi | Tắt hình trước rồi mới gỡ khung hình (`NowPlaying.showVideo`), `SafeVideoRenderer` đóng hẳn bộ giải mã | Đã xác nhận ở 1.3.11; cơ chế chưa có log chứng minh |
| Chạm video từ Home thì văng, `NullPointerException` ở `WebViewContentsClientAdapter.getDefaultVideoPoster` → `Bitmap.getWidth()` (1.3.14, có ảnh màn hình) | Lỗi của WebView Android 5/6: video không ảnh bìa thì khung gọi `getWidth()` trên ảnh rỗng. Hay gặp khi giờ sai hoặc YouTube chặn luồng nên phải mở trình phát nhúng | `EmbedPlayer` phủ `WebChromeClient.getDefaultVideoPoster()` trả ảnh 1x1 (`BLANK_POSTER`); `EmbedTest` | Sửa ở 1.3.15, chờ thử trên xe |
| Chạm bài YouTube nào cũng văng, `NetworkOnMainThreadException` ở `switchIpFamily` (1.3.10, 1.3.11) | Bài phát lỗi nên `Rescue` chạy, nó gọi `evictAll()` trên luồng giao diện; đóng kết nối TLS cũng là gọi mạng | Chỉ đánh dấu, interceptor đóng kết nối ở luồng nền; `ConnectionTest` | Có ảnh màn hình lỗi; phát hành ở 1.3.12, chờ thử trên xe. Chưa biết vì sao bài phát lỗi lúc đầu, cần Nhật ký |

Phân biệt: lỗi Java thì `CrashActivity` hiện báo cáo. App biến mất không báo gì thì nghĩ tới tầng chip (video, EQ, EGL) hoặc hết bộ nhớ,
xem các dòng trước "— app mở lại —" trong Nhật ký (`Diag.keep`).

## YouTube

| Triệu chứng | Nguyên nhân | Xử lý | Trạng thái |
|---|---|---|---|
| Có danh sách nhưng bấm phát thì quay vòng | Địa chỉ tải theo khúc bị 403 sau 1 MB đầu ở 11/36 lần đo; trước đó app không có giới hạn chờ | Phát bằng HLS, `Rescue` đổi địa chỉ và cách tải, giới hạn 40 giây | Đã xác nhận trên xe (sửa ở 1.3.10, báo ổn 23/12/2026) |
| "Sign in to confirm you're not a bot" | YouTube chặn theo IP | Thử lại có nghỉ, sau đó mở trình phát chính thức; không tìm cách lách | |
| Có danh sách nhưng bấm phát báo "máy chủ nhạc trả HTTP 403 (IPv4)", không phát được dù giờ đã đúng (log trên xe 25/12/2026; đầu xe userdebug/test-keys) | YouTube chặn luồng googlevideo theo IP; cả 3 cách của `Rescue` (đổi IPv4/IPv6, đổi cách tải, HLS) đều 403 trên mạng của xe. Không do giờ sai | Hết cách phát trực tiếp thì rơi về trình phát chính thức của YouTube: `PlayerConnection.onPlayerError` mở trình nhúng cho mọi bài YouTube lỗi (không chỉ chặn-bot); `EmbedTest.blockedStreamFallsBackToOfficialPlayer`. Trình nhúng dùng WebView (Chrome 44 của xe thực tế có chạy, xem Bài học) | Phát hành 1.3.18, chờ thử trên xe |
| Đăng nhập Google được nhưng tải playlist báo lỗi (24/12/2026) | Chưa xác nhận. Nghi dự án Google của client id mới chưa bật YouTube Data API v3, hoặc lúc đăng nhập không đánh dấu ô cho phép xem YouTube. App lại luôn báo "kiểm tra mạng" nên không thấy lý do | `GoogleAccount.ApiException` hiện lý do của Google; bật API trong Google Cloud, đăng nhập lại | 1.3.12, chờ người dùng báo |
| Đổi client id thì phiên cũ báo lỗi mãi, không mời đăng nhập lại | Google có thể trả `unauthorized_client` (phiên do client id khác cấp), app chỉ xử lý `invalid_grant` | Coi cả hai là đã đăng xuất | Có test, phát hiện khi đọc mã |
| Video chậm, lag | Chip yếu | 360p H.264 mặc định, `SmoothVideo` tự hạ độ nét | |

## Nhạc Bluetooth

| Triệu chứng | Nguyên nhân | Xử lý |
|---|---|---|
| Nhạc điện thoại phát 1-2 giây rồi tắt, app gốc của xe thì bình thường | App hãng gửi PAUSE mỗi 3 giây khi đầu xe không ở chế độ nhạc Bluetooth (5) | Broadcast `net.easyconn.a2dp.acquire` (`TsCar`) |
| Tiếng ù rồi dừng | Chưa chứng minh; nghi hiệu ứng gắn vào session 0 | EQ hệ thống mặc định tắt |
| Khoá màn hình điện thoại thì YouTube, nhạc ổ đĩa dừng | Tiếng khoá máy mở kênh A2DP, app tưởng là nhạc rồi giành audio focus | Chỉ chuyển nguồn khi AVRCP báo đang phát (`PhoneLink.confirm`, `settle`) |
| Khoá màn hình thì chính nhạc Bluetooth dừng | Chưa tìm ra | Cần Nhật ký, tên app nhạc và so với app gốc |

## Cuộc gọi

- Loa xe với mic điện thoại cùng lúc: HFP không cho phép, đừng thử lại. Gợi ý đường khác là dây AUX.
- Mic xe nhỏ hoặc không thu: `MicGain` chỉnh byte 92, nút Thử mic thu 5 giây rồi phát lại. Âm lượng cuộc gọi: broadcast `VOLUMEUP/VOLUMEDN`.

## Dẫn đường

Người dùng báo dẫn đường đã ổn trên xe (23/12/2026, bản 1.3.11; các lỗi dưới đây sửa ở 1.3.10).

| Triệu chứng | Nguyên nhân | Xử lý |
|---|---|---|
| Đi lệch mà vẫn chỉ đường cũ | Xin tuyến lại sau 10 giây làm bỏ kết quả sắp về khi 4G chậm; ngưỡng lệch 50-100 m; chỉ dẫn cũ vẫn hiện | Không xin khi `busy`; lệch 20 m kèm đổi hướng, hoặc chạy ngược chiều; `lost` ẩn chỉ dẫn; gửi hướng xe cho OSRM |
| Tuyến bắt đầu ở hẻm cách xe 100 m | OSRM `bearings` chọn đường xa chỉ vì đúng hướng | Điểm đầu cách xe quá 60 m thì tìm lại không kèm hướng |
| Tên đường là cầu đi bộ | Nominatim `zoom=17` | Dùng `zoom=16` |

Giao việc dẫn đường cho Navitel (1.3.16): Cài đặt chọn OpenStreetMap/Navitel/Google Maps; chọn Navitel thì bấm Dẫn đường gửi `google.navigation:ll=<lat>,<lon>` kèm `setPackage("com.navitel")`, nhận điểm đến lỗi thì chỉ mở app (`MapScreen.navigate`). Tài liệu Navitel cũ nên CHƯA chắc bản trên xe nhận lệnh kèm điểm đến.

| Triệu chứng | Nguyên nhân | Xử lý | Trạng thái |
|---|---|---|---|
| Chọn Navitel, bấm Dẫn đường — Navitel có tự chạy tới đúng điểm đến không, hay chỉ mở lên trống? | Chưa xác nhận: cú pháp intent của Navitel lấy từ tài liệu cũ | Có dự phòng mở app nếu intent kèm điểm đến bị từ chối | Phát hành 1.3.16, chờ thử trên xe |

## Giao diện

| Triệu chứng | Nguyên nhân | Xử lý |
|---|---|---|
| Hàng nút Nhà, Cơ quan che vùng chạm của nút phóng to trên màn hình nhỏ (thấy trước khi phát hành 1.3.14) | `HorizontalScrollView` rộng hết màn hình nhận mọi chạm trong khung của nó, kể cả chỗ trống; `elevation` của nút con không giúp được | Để rộng `wrap_content` và chừa lề phải 66dp; `TripTest` so hai khung |
| Lint báo lỗi `Orientation` | `LinearLayout` thêm nút con bằng mã mà không ghi hướng | Luôn ghi `android:orientation` |

## Người dùng đã từ chối, đừng làm lại

- Video nhỏ trong ô ảnh bìa ở Trang chính: muốn xem thì chạm ảnh bìa để mở toàn màn hình.
- Cảnh báo quá tốc độ và vẽ ngã ba, ngã tư, vòng xuyến ở Trang chính theo dữ liệu OpenStreetMap (Overpass): có ở 1.3.12, người dùng báo
  không chính xác nên gỡ (24/12/2026). OpenStreetMap ở Việt Nam thiếu `maxspeed` (Đà Nẵng chỉ 17-35% đường lớn). Mã cũ ở commit `e3be135`.
- Nút Google Maps trong trang Bản đồ (nút Maps ở Trang chính thì giữ).

## Bài học khi làm việc

- Tính năng lái xe dựa vào dữ liệu OpenStreetMap ở Việt Nam (tốc độ, giao lộ, cây xăng) dễ bị chê là sai. Đo độ phủ dữ liệu ở Đà Nẵng và nói rõ giới hạn
  TRƯỚC khi làm; cảnh báo tốc độ từng làm xong, phát hành rồi phải gỡ ngay bản sau.
- Trước khi đề xuất tính năng, nghĩ xem người dùng đang ở đâu lúc cần nó: "nhớ chỗ đỗ xe" vô ích vì đầu xe nằm trong xe.
- Gỡ một tính năng: `git restore --source=<commit trước đó>` cho tệp chỉ đổi vì nó, gỡ từng chỗ ở tệp dùng chung, rồi tìm tên lớp, id, dimens, drawable còn sót.
- Màn hình phải xem ảnh ở cả ba cỡ trước khi báo xong; test không thấy được lỗi che nhau nếu không so khung.
- Dịch vụ mạng mới: kiểm CA của nó có trong `assets/certs` bằng `LiveTest` (chỉ tin CA kèm app), và ghi vào mục Quyền riêng tư của README nơi nhận vị trí.

- `tools/build.ps1` lọc bớt dòng: thấy `e: ` trống hoặc thiếu thông tin thì đọc `%LOCALAPPDATA%\AutoCar-build\build.log`. Các dòng `e: file:///.../kotlin-stdlib...`
  do lint in ra khi mã thoát 0 thì vô hại.
- Bỏ một view khỏi layout thì tìm id đó trong toàn bộ mã Kotlin: nút Google Maps còn sót một lệnh `vis(...)` nên không biên dịch được.
- Test có việc chạy nền thì chờ đúng trạng thái (ví dụ `busy`), không `Thread.sleep` cố định, nếu không sẽ trượt khi máy bận.
- `MediaItem` tạo từ `Track` trong test phải `setUri`, nếu không trình phát ném lỗi.
- `requestPermissions` khi đang chờ hộp xin quyền khác thì có thể trả lời "từ chối" ngay: test cấp sẵn quyền vị trí và danh bạ.
- Kiểm khoá OAuth mới mà không cần đăng nhập: gọi `device/code`, rồi `token`. Trả `authorization_pending` là khoá đúng, `invalid_client` là sai.
  Cách này KHÔNG cho biết YouTube Data API đã bật hay chưa.
- Đừng gắn thêm hiệu ứng hay `Visualizer` vào session 0 theo mặc định (xem mục Nhạc Bluetooth); cột nhạc Bluetooth mặc định là mô phỏng và phải nói rõ điều đó.

- Robolectric KHÔNG bắt `NetworkOnMainThreadException`. Mã xử lý lỗi (`onPlayerError`, `Rescue`) chạy trên luồng giao diện: không mở, không đóng kết nối, không `evictAll` ở đó. Nhánh xử lý lỗi hiếm khi chạy lúc thử nên phải có test riêng.
- DNS của máy này lúc được lúc không với `openstreetmap.org`: `LiveTest` tự hỏi Google DNS khi đó (chỉ trong test). Vẫn `UnknownHostException` thì là mất mạng, không phải lỗi mã.
- Đừng kết luận nguyên nhân khi chưa đo hoặc chưa có log. Từng nói sai rằng minify làm hỏng YouTube (minify vốn tắt) và rằng Chrome 44 chắc chắn không chạy trình phát nhúng.
- Hàm mới trong interface không để cài đặt mặc định: `MapSource.road` từng bị quên ở lớp bọc trong `Core`, test vẫn đạt mà trên xe không có gì.
- Test phát nhạc phải dùng tệp WAV thật (im lặng), không dùng tệp không tồn tại, nếu không lúc đạt lúc trượt.
- Test với OSRM chọn điểm giữa đoạn đường dài, xa ngã tư.
- `curl` và `Invoke-WebRequest` trên máy này không vào được OSRM (cần TLS 1.3): thử qua `LiveTest`.
- Lệnh điều khiển trình phát cần đúng thứ tự hoặc đúng lúc rời màn hình thì gọi thẳng qua `NowPlaying`, đừng qua `MediaController`.
- Xem ảnh một view riêng: test tạm với `@GraphicsMode(NATIVE)`, sdk 34, vẽ ra PNG, xong xoá.
- Máy ảo Android 6 có cài nhưng không chạy: CPU không có ảo hoá.
