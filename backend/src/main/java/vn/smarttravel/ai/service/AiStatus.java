package vn.smarttravel.ai.service;

/** AI (Ollama) có dùng được không. Web vẫn chạy khi AI tắt; chỉ chat bị khoá. */
public interface AiStatus {

    /** Kết quả có thể được cache ngắn (xem docs/PARAMS.md, mục AI). */
    boolean online();
}
