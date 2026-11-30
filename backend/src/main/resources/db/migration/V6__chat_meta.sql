-- D14: pipeline chat. Lưu thêm cảnh báo / gợi ý lập lịch trình của câu trả lời; phiên có thời điểm cập nhật
-- (sắp xếp lịch sử) và tên (D15 đổi tên).
ALTER TABLE chat_session
    ADD COLUMN title      VARCHAR(60),
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now();
CREATE INDEX idx_chat_session_user ON chat_session (user_id, updated_at DESC);

-- meta: {"warnings":[{code,text}], "suggestPlanner":bool}; tin USER = '{}'.
-- reply_to: câu trả lời thuộc câu hỏi nào (tin USER cùng phiên); tin USER = NULL. Ghép cặp theo cột này chứ không
-- theo thứ tự id: hai câu hỏi chạy song song có thể lưu câu trả lời theo thứ tự khác (review D14 vòng 2).
ALTER TABLE chat_message
    ADD COLUMN meta     JSONB  NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN reply_to BIGINT REFERENCES chat_message (id) ON DELETE CASCADE;
CREATE INDEX idx_chat_message_reply ON chat_message (reply_to) WHERE reply_to IS NOT NULL;
