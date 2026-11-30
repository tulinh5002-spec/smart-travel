package vn.smarttravel.common.error;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void unexpectedErrorBecomes500InternalError() throws Exception {
        ResponseEntity<ProblemDetail> res = handler.unexpected(new DataIntegrityViolationException("invalid byte 0x00"));
        assertThat(res.getStatusCode().value()).isEqualTo(500);
        assertThat(res.getBody().getProperties()).containsEntry("code", "INTERNAL_ERROR");
        // Không lộ thông điệp nội bộ ra client.
        assertThat(res.getBody().getDetail()).doesNotContain("0x00");
    }

    @Test
    void budgetTooLowIs422WithMinimum() {
        ProblemDetail pd = handler.budgetTooLow(
            new vn.smarttravel.itinerary.engine.EngineExceptions.BudgetTooLowException(3_456_000));
        assertThat(pd.getStatus()).isEqualTo(422);
        assertThat(pd.getProperties()).containsEntry("code", "BUDGET_TOO_LOW").containsEntry("minBudgetVnd", 3_456_000L);
    }

    @Test
    void tripValidationIs400WithField() {
        ProblemDetail pd = handler.tripInvalid(
            new vn.smarttravel.itinerary.engine.EngineExceptions.TripValidationException("interests", "Chọn từ 1 đến 5 sở thích"));
        assertThat(pd.getStatus()).isEqualTo(400);
        assertThat(pd.getProperties()).containsEntry("code", "VALIDATION_ERROR")
            .containsEntry("errors", List.of(new FieldIssue("interests", "Chọn từ 1 đến 5 sở thích")));
    }

    @Test
    void undecodableQueryIs400() {
        ProblemDetail pd = handler.undecodableParameter(
            new org.apache.tomcat.util.http.InvalidParameterException("bad %ZZ", 400));
        assertThat(pd.getStatus()).isEqualTo(400);
        assertThat(pd.getProperties()).containsEntry("code", "VALIDATION_ERROR");
    }

    @Test
    void formPostTooLargeIs413() {
        ProblemDetail pd = handler.undecodableParameter(
            new org.apache.tomcat.util.http.InvalidParameterException("too big", 413));
        assertThat(pd.getStatus()).isEqualTo(413);
        assertThat(pd.getProperties()).containsEntry("code", "BAD_REQUEST");
    }

    @Test
    void standardMvcErrorsKeepStatusAndHeadersWithVietnameseDetail() throws Exception {
        ResponseEntity<ProblemDetail> notAllowed = handler.unexpected(
            new HttpRequestMethodNotSupportedException("POST", List.of("GET", "HEAD")));
        assertThat(notAllowed.getStatusCode().value()).isEqualTo(405);
        assertThat(notAllowed.getHeaders().getAllow()).containsExactlyInAnyOrder(HttpMethod.GET, HttpMethod.HEAD);
        assertThat(notAllowed.getBody().getProperties()).containsEntry("code", "BAD_REQUEST");
        assertThat(notAllowed.getBody().getDetail()).isEqualTo("Phương thức HTTP không được hỗ trợ");

        ResponseEntity<ProblemDetail> missing = handler.unexpected(new MissingServletRequestParameterException("q", "String"));
        assertThat(missing.getStatusCode().value()).isEqualTo(400);
        assertThat(missing.getBody().getProperties()).containsEntry("code", "VALIDATION_ERROR");
    }

    @Test
    void nonStandardStatusFallsBackInsteadOfThrowing() throws Exception {
        ResponseEntity<ProblemDetail> res = handler.unexpected(new ResponseStatusException(HttpStatusCode.valueOf(499)));
        assertThat(res.getStatusCode().value()).isEqualTo(400);
        assertThat(res.getBody().getProperties()).containsEntry("code", "VALIDATION_ERROR");
        assertThat(GlobalExceptionHandler.statusOf(599)).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    void wrappedSecurityExceptionIsRethrownForSpringSecurity() {
        var wrapped = new IllegalStateException("proxy", new AccessDeniedException("no"));
        assertThatThrownBy(() -> handler.unexpected(wrapped)).isSameAs(wrapped);
    }

    @Test
    void wrappedApiExceptionKeepsItsStatusAndCode() throws Exception {
        var wrapped = new RuntimeException("aop", ApiException.invalidField("q", "sai"));
        ResponseEntity<ProblemDetail> res = handler.unexpected(wrapped);
        assertThat(res.getStatusCode().value()).isEqualTo(400);
        assertThat(res.getBody().getProperties()).containsEntry("code", "VALIDATION_ERROR").containsKey("errors");
    }

    @Test
    void errorControllerReturnsProblemDetailWithCode() {
        var req = new MockHttpServletRequest();
        req.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 400);
        req.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api/v1/places/x");
        ResponseEntity<ProblemDetail> res = new ProblemErrorController().error(req);
        assertThat(res.getStatusCode().value()).isEqualTo(400);
        assertThat(res.getBody().getInstance()).hasToString("/api/v1/places/x");
        assertThat(res.getHeaders().getContentType().toString()).isEqualTo("application/problem+json");
        assertThat(res.getBody().getProperties()).containsEntry("code", "VALIDATION_ERROR");

        // URI gốc không tạo được java.net.URI → bỏ trống instance, không ném lỗi lồng trong /error.
        var bad = new MockHttpServletRequest();
        bad.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 400);
        bad.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/x[y]");
        ResponseEntity<ProblemDetail> badRes = new ProblemErrorController().error(bad);
        assertThat(badRes.getStatusCode().value()).isEqualTo(400);
        assertThat(badRes.getBody().getInstance()).isNull();
        assertThat(badRes.getBody().getProperties()).containsEntry("code", "VALIDATION_ERROR");

        // Không có status → 500.
        ResponseEntity<ProblemDetail> none = new ProblemErrorController().error(new MockHttpServletRequest());
        assertThat(none.getStatusCode().value()).isEqualTo(500);
        assertThat(none.getBody().getProperties()).containsEntry("code", "INTERNAL_ERROR");
        assertThat(none.getHeaders().containsHeader(HttpHeaders.ALLOW)).isFalse();
    }
}
