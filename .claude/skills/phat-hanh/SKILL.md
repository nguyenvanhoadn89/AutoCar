---
name: phat-hanh
description: Build, kiểm thử và phát hành bản mới của AutoCar lên GitHub Releases. CHỈ dùng khi người dùng nói "commit" (hoặc yêu cầu rõ ràng phát hành, release). Sửa xong tính năng thì KHÔNG tự chạy.
---

# Phát hành AutoCar

**Chỉ build APK, commit, push và phát hành khi người dùng nói "commit"** (yêu cầu ngày 23/12/2026). Sửa xong thì chạy test,
báo lại và chờ. Bản phát hành nằm ở GitHub Releases (repo công khai trong `update.properties`), app trên xe dựa vào đó để tự cập nhật.

Chạy bằng PowerShell từ thư mục gốc của dự án.

1. **Tăng phiên bản** trong `app/build.gradle.kts`: cả `versionCode` và `versionName`. Phiên bản đã phát hành thì
   không dùng lại.
2. **Cập nhật `README.md`** nếu tính năng thay đổi.
3. **Test và build**: `.\tools\build.ps1 testDebugUnitTest assembleRelease lintDebug -Plive --continue`
   (vài phút). Có test lỗi thì tìm nguyên nhân và sửa, không phát hành.
   Kết quả phải có `BUILD SUCCESSFUL`, mã thoát 0 và 0 test bị bỏ qua. Thiếu dòng kết luận thì chạy lại.
4. **Commit và push** lên `main`:
   - `git add -A`, **đọc `git status --short` rồi mới commit**: tệp lạ thì bỏ ra (bản 1.3.10 từng lẫn `.DS_Store` của máy Mac).
     Kiểm cả thông tin riêng như biển số xe, vì script chỉ tìm secret. Sau đó `.\tools\check-secrets.ps1`. Script báo lỗi thì dừng lại.
   - Git trên ổ mạng cần `-c safe.directory=* -c core.autocrlf=false -c core.fileMode=false`.
   - Tác giả commit: `nguyenvanhoadn89 <nguyenvanhoadn89@users.noreply.github.com>`, để không lộ email của máy.
5. **Phát hành**: viết ghi chú tiếng Việt ngắn gọn cho người dùng app vào một tệp tạm ngoài dự án (nội dung này
   hiện trong hộp thoại cập nhật, dùng văn bản thường, không Markdown), rồi chạy
   `.\tools\release.ps1 -NotesFile <tệp>`.
6. **Kiểm tra lại** `https://api.github.com/repos/<repo>/releases/latest` không cần đăng nhập: đúng tag, đúng
   `digest` với APK trên máy. Ngay sau khi đăng có thể báo 404 vài giây, chờ rồi thử lại.
7. **Báo lại** link Release, đường dẫn APK và những gì chưa thử được trên máy thật.

## Lưu ý

- Test chưa đạt hết (có lỗi hoặc bị bỏ qua) thì script phải dừng trước `git add`, commit và release. Bản 1.3.13 lần đầu trượt 3 test vì DNS của máy:
  tìm nguyên nhân, chạy lại cho đạt rồi mới phát hành.
- Đang build ở nền mà cuối lệnh có `git add -A` thì đừng sửa tệp trong dự án: tính năng mới sẽ lẫn vào bản sắp phát hành.

- Ghi chú phát hành không dùng `**` hay Markdown khác: bản 1.3.12 từng quên điều này.
- Gọi script bằng đường dẫn đầy đủ (`& "$PWD\tools\check-secrets.ps1"`). `& tools\...` không chạy được trong PowerShell mà `$LASTEXITCODE` vẫn là 0: phải thấy dòng "không có secret" mới coi là đạt.
- Không đưa lên GitHub hoặc in ra: `keystore.properties`, `oauth.properties`, `*.jks`.
- Không đổi khoá ký: bản ký khoá khác sẽ không cập nhật được.
- Release là công khai và máy người dùng tự nhận bản mới, nên không đăng bản chưa qua test.
- `release.ps1` dùng đăng nhập GitHub mà git đã lưu (`git credential fill`), không cần cài `gh`.
- Người dùng nói "commit và release" là đủ phép cho đúng bản đó, không áp dụng cho bản sau.
- Lỗi chưa tái hiện được thì ghi chú phát hành và lời báo phải nói rõ là chờ thử trên xe.
- Người dùng báo kết quả trên xe thì cập nhật cột trạng thái trong `phat-trien/loi-da-gap.md`.
- Thư mục `.claude/skills` cũng nằm trên GitHub công khai (người dùng đồng ý 23/12/2026): không ghi thông tin riêng vào skill.
- Đổi tính năng xong thì xem lại skill `phat-trien` có cần cập nhật không.
