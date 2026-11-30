package vn.smarttravel.itinerary.engine;

/** Ngoại lệ của engine; tầng web (D10) ánh xạ sang ProblemDetail. */
public final class EngineExceptions {

    private EngineExceptions() {
    }

    /** Đầu vào không hợp lệ → 400 {@code VALIDATION_ERROR} với {@code errors[{field, message}]}. */
    public static final class TripValidationException extends RuntimeException {
        private final String field;

        public TripValidationException(String field, String message) {
            super(message);
            this.field = field;
        }

        public String field() {
            return field;
        }
    }

    /** Ngân sách không đủ chi phí cố định → 422 {@code BUDGET_TOO_LOW {minBudgetVnd}}. */
    public static final class BudgetTooLowException extends RuntimeException {
        private final long minBudgetVnd;

        public BudgetTooLowException(long minBudgetVnd) {
            super("Ngân sách tối thiểu khoảng " + minBudgetVnd + " đ");
            this.minBudgetVnd = minBudgetVnd;
        }

        public long minBudgetVnd() {
            return minBudgetVnd;
        }
    }
}
