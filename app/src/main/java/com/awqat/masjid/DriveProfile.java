package com.awqat.masjid;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Locale;

record DriveProfile(String id, String name, String email, String imageUrl) {
    private static final int IMAGE_LIMIT = 384 * 1024;
    private static final int DECODE_LIMIT = 2048;

    String displayName() { return name.isEmpty() ? email : name; }

    Bitmap fetchAvatar() throws IOException {
        URI address = avatarAddress(imageUrl);
        if (address == null) return null;
        HttpURLConnection request = (HttpURLConnection) address.toURL().openConnection();
        request.setConnectTimeout(4500);
        request.setReadTimeout(4500);
        request.setInstanceFollowRedirects(false);
        request.setRequestProperty("Accept", "image/*");
        try {
            if (request.getResponseCode() != 200 || request.getContentLength() > IMAGE_LIMIT
                    || request.getContentType() == null || !request.getContentType().startsWith("image/")) return null;
            try (InputStream input = request.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] bytes = new byte[8192];
                int count;
                while ((count = input.read(bytes)) != -1) {
                    if (output.size() + count > IMAGE_LIMIT) return null;
                    output.write(bytes, 0, count);
                }
                byte[] image = output.toByteArray();
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(image, 0, image.length, options);
                int size = Math.max(options.outWidth, options.outHeight);
                if (options.outWidth <= 0 || options.outHeight <= 0 || size > DECODE_LIMIT) return null;
                options.inJustDecodeBounds = false;
                while (size > 192) {
                    options.inSampleSize = Math.max(1, options.inSampleSize) * 2;
                    size /= 2;
                }
                return BitmapFactory.decodeByteArray(image, 0, image.length, options);
            }
        } finally {
            request.disconnect();
        }
    }

    static URI avatarAddress(String value) {
        if (value == null || value.trim().isEmpty() || value.length() > 2048) return null;
        try {
            URI address = URI.create(value);
            String host = address.getHost() == null ? "" : address.getHost().toLowerCase(Locale.ROOT);
            if (!"https".equalsIgnoreCase(address.getScheme())
                    || (!host.equals("googleusercontent.com") && !host.endsWith(".googleusercontent.com"))
                    || address.getRawUserInfo() != null || (address.getPort() != -1 && address.getPort() != 443)) return null;
            return address;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}
