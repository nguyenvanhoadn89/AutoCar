package com.nhaceq.app.download;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Tạo thẻ ID3v2.3 gồm tên bài, ca sĩ và ảnh bìa JPEG. */
final class Id3 {
    private Id3() {
    }

    static byte[] create(String title, String artist, byte[] jpeg) {
        ByteArrayOutputStream frames = new ByteArrayOutputStream();
        text(frames, "TIT2", title);
        text(frames, "TPE1", artist);
        if (jpeg != null) {
            ByteArrayOutputStream picture = new ByteArrayOutputStream();
            picture.write(0); // mã ISO-8859-1 cho phần mô tả
            byte[] mime = "image/jpeg\0".getBytes(StandardCharsets.ISO_8859_1);
            picture.write(mime, 0, mime.length);
            picture.write(3); // ảnh bìa trước
            picture.write(0); // mô tả trống
            picture.write(jpeg, 0, jpeg.length);
            frame(frames, "APIC", picture.toByteArray());
        }
        int size = frames.size();
        return ByteBuffer.allocate(10 + size)
                .put(new byte[]{'I', 'D', '3', 3, 0, 0})
                // Kích thước lưu 7 bit mỗi byte
                .put((byte) (size >> 21 & 0x7F)).put((byte) (size >> 14 & 0x7F))
                .put((byte) (size >> 7 & 0x7F)).put((byte) (size & 0x7F))
                .put(frames.toByteArray()).array();
    }

    private static void text(ByteArrayOutputStream out, String id, String value) {
        if (!value.isEmpty()) {
            byte[] utf16 = value.getBytes(StandardCharsets.UTF_16LE);
            // 1 = UTF-16 có BOM
            frame(out, id, ByteBuffer.allocate(3 + utf16.length)
                    .put(new byte[]{1, (byte) 0xFF, (byte) 0xFE}).put(utf16).array());
        }
    }

    private static void frame(ByteArrayOutputStream out, String id, byte[] body) {
        byte[] header = ByteBuffer.allocate(10).put(id.getBytes(StandardCharsets.US_ASCII))
                .putInt(body.length).putShort((short) 0).array();
        out.write(header, 0, header.length);
        out.write(body, 0, body.length);
    }
}