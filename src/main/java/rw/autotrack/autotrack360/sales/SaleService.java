package rw.autotrack.autotrack360.sales;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import rw.autotrack.autotrack360.inventory.InventoryItem;
import rw.autotrack.autotrack360.inventory.InventoryService;
import rw.autotrack.autotrack360.inventory.InventoryStatus;
import rw.autotrack.autotrack360.notification.EmailService;
import rw.autotrack.autotrack360.notification.SmsService;
import rw.autotrack.autotrack360.user.Role;
import rw.autotrack.autotrack360.user.User;
import rw.autotrack.autotrack360.user.UserRepository;
import rw.autotrack.autotrack360.vehicle.Vehicle;
import rw.autotrack.autotrack360.vehicle.VehicleService;
import rw.autotrack.autotrack360.vehicle.VehicleStatus;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SaleService {

    private final SaleRepository saleRepository;
    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;
    private final VehicleService vehicleService;
    private final InventoryService inventoryService;
    private final SmsService smsService;
    private final EmailService emailService;

    public SaleDTOs.CustomerDTO createCustomer(SaleDTOs.CreateCustomerRequest req) {
        Customer customer = Customer.builder()
                .name(req.getName()).phone(req.getPhone()).email(req.getEmail())
                .build();
        return SaleDTOs.CustomerDTO.from(customerRepository.save(customer));
    }

    public List<SaleDTOs.CustomerDTO> findAllCustomers() {
        return customerRepository.findAll().stream()
                .map(SaleDTOs.CustomerDTO::from).collect(Collectors.toList());
    }

    public SaleDTOs.SaleDTO createSale(SaleDTOs.CreateSaleRequest req) {
        Customer customer = resolveCustomer(req.getCustomerId());
        Vehicle vehicle = vehicleService.getEntity(req.getVehicleId());

        if (vehicle.getStatus() != VehicleStatus.AVAILABLE) {
            throw new RuntimeException("This vehicle is not available for purchase");
        }
        if (saleRepository.existsByVehicleId(vehicle.getId())) {
            throw new RuntimeException("This vehicle has already been ordered");
        }

        Sale sale = Sale.builder()
                .customer(customer)
                .vehicle(vehicle)
                .totalAmount(req.getTotalAmount())
                .status(SaleStatus.PENDING)
                .build();

        try {
            InventoryItem item = inventoryService.getByVehicleId(vehicle.getId());
            item.setStatus(InventoryStatus.RESERVED);
        } catch (Exception ignored) {}

        Sale saved = saleRepository.save(sale);

        // Notify customer via SMS + Email
        if (customer.getPhone() != null && !customer.getPhone().isBlank()) {
            smsService.send(customer.getPhone(),
                    "Dear " + customer.getName() + ", your order for " + vehicle.getMake()
                    + " " + vehicle.getModel() + " has been received. Sale ID: #" + saved.getId()
                    + ". AutoTrack360");
        }
        emailService.sendOrderConfirmation(
            customer.getEmail(), customer.getName(),
            vehicle.getMake(), vehicle.getModel(),
            String.valueOf(saved.getId()),
            req.getTotalAmount().toPlainString()
        );

        return SaleDTOs.SaleDTO.from(saved);
    }

    public SaleDTOs.SaleDTO completeSale(Long id) {
        Sale sale = saleRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Sale not found"));
        sale.setStatus(SaleStatus.COMPLETED);
        sale.getVehicle().setStatus(VehicleStatus.SOLD);

        try {
            InventoryItem item = inventoryService.getByVehicleId(sale.getVehicle().getId());
            item.setStatus(InventoryStatus.SOLD);
        } catch (Exception ignored) {}

        Sale saved = saleRepository.save(sale);

        // SMS confirmation to customer
        smsService.sendSaleConfirmation(
                sale.getCustomer().getPhone(),
                sale.getCustomer().getName(),
                sale.getVehicle().getMake(),
                sale.getVehicle().getModel(),
                String.valueOf(saved.getId())
        );

        return SaleDTOs.SaleDTO.from(saved);
    }

    public List<SaleDTOs.SaleDTO> findAll() {
        User currentUser = getCurrentUser().orElse(null);
        if (currentUser != null && currentUser.getRole() == Role.CUSTOMER) {
            return customerRepository.findByEmail(currentUser.getEmail())
                    .map(c -> saleRepository.findByCustomerId(c.getId()).stream()
                            .map(SaleDTOs.SaleDTO::from).collect(Collectors.toList()))
                    .orElse(Collections.emptyList());
        }
        return saleRepository.findAll().stream().map(SaleDTOs.SaleDTO::from).collect(Collectors.toList());
    }

    private Customer resolveCustomer(Long customerId) {
        if (customerId != null) {
            return customerRepository.findById(customerId)
                    .orElseThrow(() -> new RuntimeException("Customer not found"));
        }

        User user = getCurrentUser()
                .orElseThrow(() -> new RuntimeException("Customer ID is required"));

        if (user.getRole() != Role.CUSTOMER) {
            throw new RuntimeException("Customer ID is required");
        }

        return customerRepository.findByEmail(user.getEmail())
                .orElseGet(() -> customerRepository.save(Customer.builder()
                        .name(user.getName())
                        .email(user.getEmail())
                        .phone(user.getPhone())
                        .build()));
    }

    private Optional<User> getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null) {
            return Optional.empty();
        }
        return userRepository.findByEmail(auth.getName());
    }

    public SaleDTOs.SaleDTO findById(Long id) {
        return saleRepository.findById(id).map(SaleDTOs.SaleDTO::from)
                .orElseThrow(() -> new RuntimeException("Sale not found"));
    }
}
