package com.eventshare.service;

import java.io.BufferedInputStream;
import java.io.IOException;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Component
class ImageUploadValidation {
    private final long maxFileBytes;

    ImageUploadValidation(MultipartProperties multipart) {
        this.maxFileBytes = multipart.getMaxFileSize().toBytes();
    }

    void checkSize(MultipartFile file) {
        if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "file is empty");
        if (file.getSize() > maxFileBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "file is too large");
        }
    }

    static String format(BufferedInputStream content) throws IOException {
        content.mark(16);
        byte[] header = content.readNBytes(16);
        content.reset();
        if (startsAt(header, 0, 0xff, 0xd8, 0xff)) return "jpg";
        if (startsAt(header, 0, 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a)) return "png";
        if (startsAt(header, 0, 'R', 'I', 'F', 'F') && startsAt(header, 8, 'W', 'E', 'B', 'P')
                && (startsAt(header, 12, 'V', 'P', '8', ' ') || startsAt(header, 12, 'V', 'P', '8', 'L')
                || startsAt(header, 12, 'V', 'P', '8', 'X'))) return "webp";
        throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "only JPEG, PNG and WebP are supported");
    }

    private static boolean startsAt(byte[] bytes, int offset, int... signature) {
        if (bytes.length < offset + signature.length) return false;
        for (int i = 0; i < signature.length; i++) {
            if (Byte.toUnsignedInt(bytes[offset + i]) != signature[i]) return false;
        }
        return true;
    }
}
