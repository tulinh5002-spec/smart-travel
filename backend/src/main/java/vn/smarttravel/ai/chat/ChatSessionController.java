package vn.smarttravel.ai.chat;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.smarttravel.ai.chat.ChatSessionDtos.MessageDto;
import vn.smarttravel.ai.chat.ChatSessionDtos.Quota;
import vn.smarttravel.ai.chat.ChatSessionDtos.RenameRequest;
import vn.smarttravel.ai.chat.ChatSessionDtos.SessionSummary;
import vn.smarttravel.common.error.ApiException;

import java.util.List;
import java.util.UUID;

/**
 * Lịch sử chat (D15, docs/API.md): `GET/DELETE /chat/sessions` (cần đăng nhập), `GET …/{id}/messages`,
 * `PATCH/DELETE …/{id}` (chủ phiên; phiên của khách: ai có id), `GET /chat/quota` (khách theo IP, user theo id).
 */
@RestController
@RequestMapping("/api/v1/chat")
public class ChatSessionController {

    private final ChatSessionService service;

    public ChatSessionController(ChatSessionService service) {
        this.service = service;
    }

    @GetMapping("/sessions")
    public List<SessionSummary> list(Authentication auth) {
        return service.list(requiredUserId(auth));
    }

    @DeleteMapping("/sessions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAll(Authentication auth) {
        service.deleteAll(requiredUserId(auth));
    }

    @GetMapping("/sessions/{id}/messages")
    public List<MessageDto> messages(@PathVariable UUID id, Authentication auth) {
        return service.messages(id, optionalUserId(auth));
    }

    @PatchMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rename(@PathVariable UUID id, @RequestBody RenameRequest body, Authentication auth) {
        service.rename(id, optionalUserId(auth), body == null ? null : body.title());
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, Authentication auth) {
        service.delete(id, optionalUserId(auth));
    }

    @GetMapping("/quota")
    public Quota quota(Authentication auth, HttpServletRequest http) {
        return service.quota(optionalUserId(auth), http.getRemoteAddr());
    }

    private static long requiredUserId(Authentication auth) {
        Long id = optionalUserId(auth);
        if (id == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Cần đăng nhập");
        return id;
    }

    /** Có Bearer hợp lệ → id user; khách → null (giống ChatController). */
    private static Long optionalUserId(Authentication auth) {
        if (!(auth instanceof JwtAuthenticationToken)) return null;
        try {
            return Long.parseLong(auth.getName());
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Token không hợp lệ");
        }
    }
}
