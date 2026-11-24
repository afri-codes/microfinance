package tz.com.microfinace.fraud.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fraud.entities.FraudScanState;

public interface FraudScanStateRepository extends JpaRepository<FraudScanState, String> {
}
