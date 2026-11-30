package vn.smarttravel.ai.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.smarttravel.ai.service.AiStatus;

/** `GET /ai/status` (công khai): FE dùng để khoá chat/Copilot khi AI tắt. */
@RestController
@RequestMapping("/api/v1/ai")
public class AiController {

    public record StatusDto(boolean online) {}

    private final AiStatus status;

    public AiController(AiStatus status) {
        this.status = status;
    }

    @GetMapping("/status")
    public StatusDto status() {
        return new StatusDto(status.online());
    }
}
