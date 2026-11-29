package vn.edu.hcmuaf.fit.tmdt_nhomle.model;

public record OrderFilter(Stage stage, Payment payment) {
    public enum Stage { ALL, DELIVERED, NOT_DELIVERED, SHIPPING, CANCELLED, CONFIRMED, PROCESSING, PENDING_PAYMENT }
    public enum Payment { ALL, PAID, UNPAID, DEPOSIT }
    public static final OrderFilter ALL = new OrderFilter(Stage.ALL, Payment.ALL);
    public OrderFilter {
        if (stage == null) stage = Stage.ALL;
        if (payment == null) payment = Payment.ALL;
    }
}
