package vn.smarttravel.ai.chat;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * Dựng prompt chat (docs/TECH.md 7.3 bước 7). Thứ tự: system cố định → lịch sử → tin cuối (DỮ KIỆN + NGỮ CẢNH +
 * câu hỏi). Phần đầu giống nhau giữa các lượt nên Ollama dùng lại được bộ nhớ đệm prompt (CPU đọc ~10 token/s).
 * Hàm thuần.
 */
public final class PromptBuilder {

    private PromptBuilder() {}

    /** Một khối ngữ cảnh đã gắn mã nguồn; {@code untrusted} = review của người dùng. */
    public record Block(String key, boolean untrusted, String text) {}

    public record Turn(boolean user, String content) {}

    /** Giới hạn độ dài (ký tự) để prompt không phình — xem docs/PARAMS.md mục Chat. */
    public record Limits(int contextChars, int chunkChars, int historyAnswerChars) {}

    public static List<Message> build(String system, List<Turn> history, List<String> facts, List<Block> context,
                                      String today, String question, Limits limits) {
        List<Message> out = new ArrayList<>();
        out.add(new SystemMessage(system));
        for (Turn t : history) {
            out.add(t.user() ? new UserMessage(t.content())
                : new AssistantMessage(cut(t.content(), limits.historyAnswerChars())));
        }
        out.add(new UserMessage(finalMessage(facts, context, today, question, limits)));
        return out;
    }

    static String finalMessage(List<String> facts, List<Block> context, String today, String question, Limits limits) {
        StringBuilder sb = new StringBuilder();
        sb.append("DỮ KIỆN (nguồn duy nhất cho giá và giờ):\n");
        if (facts.isEmpty()) sb.append("(không có)\n");
        for (String f : facts) sb.append(f).append('\n');

        sb.append("\nNGỮ CẢNH:\n");
        int budget = limits.contextChars();
        List<String> trusted = new ArrayList<>();
        List<String> untrusted = new ArrayList<>();
        for (Block b : context) {
            if (budget <= 0) break;
            String text = cut(b.text(), Math.min(limits.chunkChars(), budget));
            budget -= text.length();
            if (b.untrusted()) {
                untrusted.add("[" + b.key() + "] " + neutralize(text));
            } else {
                trusted.add("[" + b.key() + "] " + text);
            }
        }
        if (trusted.isEmpty() && untrusted.isEmpty()) sb.append("(không có)\n");
        for (String t : trusted) sb.append(t).append('\n');
        if (!untrusted.isEmpty()) {
            sb.append("<untrusted>\n");
            for (String u : untrusted) sb.append(u).append('\n');
            sb.append("</untrusted>\n");
        }
        sb.append("\nHôm nay: ").append(today).append('\n');
        sb.append("Câu hỏi: ").append(question);
        return sb.toString();
    }

    /**
     * Review không thể giả thẻ `</untrusted>` dưới bất kỳ dạng nào (lồng thẻ, thuộc tính…): mọi `<`/`>` đổi
     * thành `‹`/`›`. Xoá thẻ theo regex một lượt từng lách được bằng `<</untrusted>/untrusted>` (review D14).
     */
    static String neutralize(String text) {
        return text.replace('<', '‹').replace('>', '›');
    }

    /** Cắt theo code point, thêm "…" khi bị cắt. */
    static String cut(String s, int max) {
        if (max <= 0) return "";
        if (s.codePointCount(0, s.length()) <= max) return s;
        int end = s.offsetByCodePoints(0, Math.max(0, max - 1));
        return s.substring(0, end).stripTrailing() + "…";
    }
}
