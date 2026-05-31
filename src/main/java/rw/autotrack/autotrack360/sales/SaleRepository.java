package rw.autotrack.autotrack360.sales;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SaleRepository extends JpaRepository<Sale, Long> {
    long countByStatus(SaleStatus status);
    List<Sale> findByCustomerId(Long customerId);
    boolean existsByVehicleId(Long vehicleId);
}
