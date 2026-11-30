package vn.smarttravel.ai.fake;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import reactor.core.publisher.Flux;
import vn.smarttravel.ai.rag.RagIndexer;
import vn.smarttravel.ai.service.AiStatus;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/**
 * Profile `ai-fake` (docs/TECH.md mục 8): không cần Ollama. Embedding = túi từ (bỏ dấu, chữ thường) băm vào
 * {@link RagIndexer#DIMENSIONS} chiều rồi chuẩn hoá — tất định, câu cùng từ thì gần nhau. Chat trả câu cố định.
 */
@Configuration(proxyBeanMethods = false)
@Profile("ai-fake")
public class FakeAiConfig {

    /** Câu trả lời của {@link FakeChatModel}; không chứa số (D14/D20 kiểm "LLM không sinh số"). */
    public static final String SCRIPTED_REPLY = "Đây là câu trả lời thử nghiệm của trợ lý Đà Nẵng.";

    @Bean
    EmbeddingModel fakeEmbeddingModel() {
        return new FakeEmbeddingModel();
    }

    @Bean
    ChatModel fakeChatModel() {
        return new FakeChatModel();
    }

    @Bean
    AiStatus fakeAiStatus() {
        return () -> true;
    }

    public static final class FakeEmbeddingModel implements EmbeddingModel {

        private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{Nd}]+");
        private static final Pattern MARKS = Pattern.compile("\\p{M}+");

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<Embedding> out = new ArrayList<>();
            List<String> texts = request.getInstructions();
            for (int i = 0; i < texts.size(); i++) out.add(new Embedding(vector(texts.get(i)), i));
            return new EmbeddingResponse(out);
        }

        @Override
        public float[] embed(Document document) {
            return vector(document.getText());
        }

        @Override
        public int dimensions() {
            return RagIndexer.DIMENSIONS;
        }

        public static float[] vector(String text) {
            float[] v = new float[RagIndexer.DIMENSIONS];
            String plain = MARKS.matcher(Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD))
                .replaceAll("").replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT);
            for (String w : NON_WORD.split(plain)) {
                if (w.isEmpty()) continue;
                CRC32 crc = new CRC32();
                crc.update(w.getBytes(StandardCharsets.UTF_8));
                long h = crc.getValue();
                v[(int) (h % RagIndexer.DIMENSIONS)] += ((h >>> 16) & 1) == 0 ? 1f : -1f;
            }
            double norm = 0;
            for (float x : v) norm += x * x;
            if (norm == 0) {
                v[0] = 1f; // text rỗng: vector đơn vị cố định (pgvector cosine không nhận vector 0)
                return v;
            }
            float inv = (float) (1 / Math.sqrt(norm));
            for (int i = 0; i < v.length; i++) v[i] *= inv;
            return v;
        }
    }

    public static final class FakeChatModel implements ChatModel {

        @Override
        public ChatResponse call(Prompt prompt) {
            return new ChatResponse(List.of(new Generation(new AssistantMessage(SCRIPTED_REPLY))));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.fromArray(SCRIPTED_REPLY.split("(?<= )"))
                .map(t -> new ChatResponse(List.of(new Generation(new AssistantMessage(t)))));
        }
    }
}
