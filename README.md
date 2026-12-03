# MTZ Keeper (bản thử)

Apply file .mtz trên HyperOS mà không cần root hay Shizuku. Theme Manager bị chặn mạng bằng VPN cục bộ để thử xem theme còn bị reset hay không.

## Build APK
- **Cách 1 (GitHub):** tạo repo mới, push toàn bộ thư mục này lên nhánh `main`. Mở tab Actions → "Build APK" → tải artifact `MtzKeeper-apk`.
- **Cách 2:** mở thư mục bằng Android Studio → Build → Build APK(s).

## Cách test
1. Mở app, bấm **Bật chặn mạng Theme Manager** rồi cho phép VPN.
2. Bấm **Chọn file .mtz**, sau đó bấm **Apply theme**.
3. Để máy 5–10 phút, khoá/mở màn hình vài lần.
4. Nếu theme bị trả về, bấm **Ghi mốc: theme VỪA BỊ RESET**, rồi chụp phần nhật ký gửi lại.

Gợi ý: nên test thêm một lần sau khi vào *Mở cài đặt app Theme Manager* → **Buộc dừng**, rồi mới apply.
