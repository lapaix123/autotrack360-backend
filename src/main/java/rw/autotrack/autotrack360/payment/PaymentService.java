package rw.autotrack.autotrack360.payment;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import rw.autotrack.autotrack360.sales.Sale;
import rw.autotrack.autotrack360.sales.SaleRepository;
import rw.autotrack.autotrack360.sales.SaleStatus;
import rw.autotrack.autotrack360.user.Role;
import rw.autotrack.autotrack360.user.User;
import rw.autotrack.autotrack360.user.UserRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final SaleRepository saleRepository;
    private final UserRepository userRepository;

    public PaymentDTO record(PaymentDTO.CreatePaymentRequest req) {
        Sale sale = saleRepository.findById(req.getSaleId())
                .orElseThrow(() -> new RuntimeException("Sale not found"));

        if (sale.getStatus() != SaleStatus.PENDING) {
            throw new RuntimeException("This order is no longer pending payment");
        }

        assertCustomerOwnsSale(sale);

        if (req.getAmount() == null || req.getAmount().signum() <= 0) {
            throw new RuntimeException("Payment amount must be greater than zero");
        }

        Payment payment = Payment.builder()
                .sale(sale)
                .amount(req.getAmount())
                .date(LocalDate.now())
                .build();
        System.out.println("[NOTIFICATION] Payment of " + req.getAmount() + " recorded for sale #" + req.getSaleId());
        return PaymentDTO.from(paymentRepository.save(payment));
    }

    public List<PaymentDTO> findBySale(Long saleId) {
        Sale sale = saleRepository.findById(saleId)
                .orElseThrow(() -> new RuntimeException("Sale not found"));
        assertCustomerOwnsSale(sale);
        return paymentRepository.findBySaleId(saleId).stream()
                .map(PaymentDTO::from).collect(Collectors.toList());
    }

    public List<PaymentDTO> findAll() {
        User currentUser = getCurrentUser().orElse(null);
        if (currentUser != null && currentUser.getRole() == Role.CUSTOMER) {
            return paymentRepository.findAll().stream()
                    .filter(p -> p.getSale().getCustomer().getEmail().equalsIgnoreCase(currentUser.getEmail()))
                    .map(PaymentDTO::from)
                    .collect(Collectors.toList());
        }
        return paymentRepository.findAll().stream().map(PaymentDTO::from).collect(Collectors.toList());
    }

    private void assertCustomerOwnsSale(Sale sale) {
        User currentUser = getCurrentUser().orElse(null);
        if (currentUser == null || currentUser.getRole() != Role.CUSTOMER) {
            return;
        }
        String customerEmail = sale.getCustomer().getEmail();
        if (customerEmail == null || !customerEmail.equalsIgnoreCase(currentUser.getEmail())) {
            throw new RuntimeException("You can only pay for your own orders");
        }
    }

    private Optional<User> getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null) {
            return Optional.empty();
        }
        return userRepository.findByEmail(auth.getName());
    }
}
