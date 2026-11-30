package vn.smarttravel.common.error;

import java.io.IOException;

/** Body request (chunked, không có Content-Length) đọc vượt trần của RequestSizeConfig → 413. */
public class BodyTooLargeException extends IOException {
    public BodyTooLargeException(long limit) {
        super("Request body vượt " + limit + " byte");
    }
}
