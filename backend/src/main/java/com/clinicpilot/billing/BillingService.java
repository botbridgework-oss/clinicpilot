package com.clinicpilot.billing;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinicpilot.appointment.Appointment;
import com.clinicpilot.appointment.AppointmentRepository;
import com.clinicpilot.appointment.AppointmentStatus;
import com.clinicpilot.common.AuditLogger;
import com.clinicpilot.common.ConflictException;
import com.clinicpilot.common.InvalidFieldException;
import com.clinicpilot.common.NotFoundException;
import com.clinicpilot.security.CurrentUser;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * What a visit was charged and what has been received for it. Every change
 * locks the appointment row first, so two people taking money for the same
 * visit at once cannot overpay it between them.
 */
@Service
public class BillingService {

    public static final String VISIT_NOT_BILLABLE = "VISIT_NOT_BILLABLE";
    public static final String NOT_BILLED = "NOT_BILLED";
    public static final String OVERPAYMENT = "OVERPAYMENT";
    public static final String BELOW_PAID = "BELOW_PAID";
    public static final String ALREADY_VOIDED = "ALREADY_VOIDED";

    private final AppointmentRepository appointments;
    private final PaymentRepository payments;
    private final AuditLogger audit;
    private final Clock clock;

    public BillingService(AppointmentRepository appointments, PaymentRepository payments, AuditLogger audit,
                          Clock clock) {
        this.appointments = appointments;
        this.payments = payments;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public BillingResponse get(UUID appointmentId) {
        Appointment appointment = appointments.findById(appointmentId).orElseThrow(BillingService::visitNotFound);
        return response(appointment);
    }

    /** Sets or corrects what the visit is charged. 0 records a free visit. */
    @Transactional
    public BillingResponse setBill(UUID appointmentId, BigDecimal amount, CurrentUser user) {
        if (!Bill.isValidAmount(amount, true)) {
            throw new InvalidFieldException("amount", "Enter an amount of 0 or more, with at most 2 decimal places");
        }
        Appointment appointment = lockVisit(appointmentId);
        if (appointment.getStatus() == AppointmentStatus.CANCELLED
                || appointment.getStatus() == AppointmentStatus.NO_SHOW) {
            throw new ConflictException(VISIT_NOT_BILLABLE, "A cancelled or missed appointment cannot be billed.");
        }
        Bill bill = Bill.of(appointment.getBilledAmount(), payments.findByAppointmentIdOrderByPaidAtAsc(appointmentId));
        if (!bill.canBeBilledAt(amount)) {
            throw new ConflictException(BELOW_PAID,
                    "₹" + bill.paid().toPlainString() + " has already been received for this visit. "
                            + "Void a payment first if the bill should be lower.");
        }
        BigDecimal before = appointment.getBilledAmount();
        appointment.setBilledAmount(amount);
        appointments.saveAndFlush(appointment);

        Map<String, Object> oldValue = new LinkedHashMap<>();
        oldValue.put("billedAmount", before == null ? null : before.toPlainString());
        audit.record(user.userId(), "VISIT_BILLED", "APPOINTMENT", appointment.getId(), oldValue,
                Map.of("billedAmount", amount.toPlainString()));
        return response(appointment);
    }

    /** Records money received. Refused without a bill, or beyond what is still owed. */
    @Transactional
    public BillingResponse addPayment(UUID appointmentId, PaymentRequest request, CurrentUser user) {
        if (!Bill.isValidAmount(request.amount(), false)) {
            throw new InvalidFieldException("amount", "Enter an amount above 0, with at most 2 decimal places");
        }
        Appointment appointment = lockVisit(appointmentId);
        Bill bill = Bill.of(appointment.getBilledAmount(), payments.findByAppointmentIdOrderByPaidAtAsc(appointmentId));
        if (bill.billed() == null) {
            throw new ConflictException(NOT_BILLED, "Enter the bill amount for this visit before taking a payment.");
        }
        if (!bill.canAccept(request.amount())) {
            throw new ConflictException(OVERPAYMENT,
                    "Only ₹" + bill.pending().toPlainString() + " is still due for this visit.");
        }
        Payment payment = payments.saveAndFlush(new Payment(
                appointment.getId(), appointment.getPatient().getId(), request.amount(), request.mode(),
                blankToNull(request.referenceNo()), clock.instant(), user.userId()));

        Map<String, Object> newValue = new LinkedHashMap<>();
        newValue.put("appointmentId", appointment.getId().toString());
        newValue.put("amount", request.amount().toPlainString());
        newValue.put("mode", request.mode().name());
        audit.record(user.userId(), "PAYMENT_RECORDED", "PAYMENT", payment.getId(), null, newValue);
        return response(appointment);
    }

    /** Takes a payment out of every total, keeping the record and the reason. */
    @Transactional
    public BillingResponse voidPayment(UUID paymentId, String reason, CurrentUser user) {
        Payment found = payments.findById(paymentId).orElseThrow(() -> new NotFoundException("Payment not found"));
        // Same lock order as taking a payment: the visit first, then the payment.
        Appointment appointment = lockVisit(found.getAppointmentId());
        Payment payment = payments.findForUpdate(paymentId)
                .orElseThrow(() -> new NotFoundException("Payment not found"));
        if (payment.isVoided()) {
            throw new ConflictException(ALREADY_VOIDED, "This payment has already been voided.");
        }
        payment.voidPayment(user.userId(), reason.trim(), clock.instant());
        payments.saveAndFlush(payment);

        audit.record(user.userId(), "PAYMENT_VOIDED", "PAYMENT", payment.getId(),
                Map.of("amount", payment.getAmount().toPlainString()), Map.of("voidReason", reason.trim()));
        return response(appointment);
    }

    private Appointment lockVisit(UUID appointmentId) {
        return appointments.findForUpdate(appointmentId).orElseThrow(BillingService::visitNotFound);
    }

    private BillingResponse response(Appointment appointment) {
        List<Payment> all = payments.findByAppointmentIdOrderByPaidAtAsc(appointment.getId());
        Bill bill = Bill.of(appointment.getBilledAmount(), all);
        return new BillingResponse(appointment.getId(), bill.billed(), bill.paid(), bill.pending(),
                all.stream().map(PaymentResponse::from).toList());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static NotFoundException visitNotFound() {
        return new NotFoundException("Appointment not found");
    }

    public record BillRequest(@NotNull(message = "Amount is required") BigDecimal amount) {
    }

    public record PaymentRequest(
            @NotNull(message = "Amount is required") BigDecimal amount,
            @NotNull(message = "Payment mode is required") Payment.Mode mode,
            @Size(max = 100, message = "Reference must be at most 100 characters") String referenceNo) {
    }

    public record VoidRequest(
            @NotBlank(message = "A reason is required to void a payment")
            @Size(max = 500, message = "Reason must be at most 500 characters")
            String reason) {
    }

    public record PaymentResponse(UUID id, BigDecimal amount, Payment.Mode mode, String referenceNo,
                                  Instant paidAt, boolean voided, Instant voidedAt, String voidReason) {

        static PaymentResponse from(Payment payment) {
            return new PaymentResponse(payment.getId(), payment.getAmount(), payment.getMode(),
                    payment.getReferenceNo(), payment.getPaidAt(), payment.isVoided(), payment.getVoidedAt(),
                    payment.getVoidReason());
        }
    }

    /** {@code billedAmount} is null until the visit is billed. {@code paidAmount} excludes voided payments. */
    public record BillingResponse(UUID appointmentId, BigDecimal billedAmount, BigDecimal paidAmount,
                                  BigDecimal pendingAmount, List<PaymentResponse> payments) {
    }
}
