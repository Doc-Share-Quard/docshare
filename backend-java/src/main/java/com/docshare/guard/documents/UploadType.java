package com.docshare.guard.documents;

import java.io.IOException;
import java.io.PushbackInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class UploadType {
    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
    private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};
    private static final byte[] PDF = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private final Set<String> allowed;

    UploadType(@Value("${docshare.storage.allowed-types}") String allowedTypes) {
        allowed = Set.copyOf(Arrays.stream(allowedTypes.split(",")).map(String::strip).toList());
    }

    String inspect(String name, PushbackInputStream stream) throws IOException {
        byte[] prefix = stream.readNBytes(8);
        stream.unread(prefix);
        String lower = name.toLowerCase(Locale.ROOT);
        String type = null;
        if (lower.endsWith(".pdf") && startsWith(prefix, PDF)) {
            type = "application/pdf";
        } else if (lower.endsWith(".png") && startsWith(prefix, PNG)) {
            type = "image/png";
        } else if ((lower.endsWith(".jpg") || lower.endsWith(".jpeg")) && startsWith(prefix, JPEG)) {
            type = "image/jpeg";
        }
        if (type == null || !allowed.contains(type)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported file type");
        }
        return type;
    }

    private boolean startsWith(byte[] prefix, byte[] signature) {
        return prefix.length >= signature.length
                && Arrays.equals(prefix, 0, signature.length, signature, 0, signature.length);
    }
}
