package vn.smarttravel.common.error;

/** Một lỗi theo trường trong ProblemDetail `errors:[{field,message}]` (docs/API.md). */
public record FieldIssue(String field, String message) {}
