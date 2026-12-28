package ai.swaadh.model;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PinAttemptRepository extends JpaRepository<PinAttempt, Long> {
    int countByAppAndAddressAndAttemptedAtAfter(String app, String address, Instant since);

    int countByAppAndAttemptedAtAfter(String app, Instant since);

    void deleteByAppAndAddress(String app, String address);

    void deleteByAttemptedAtBefore(Instant before);

    int countByAppStartingWithAndAddressAndAttemptedAtAfter(String appPrefix, String address, Instant since);

    void deleteByAppStartingWithAndAddress(String appPrefix, String address);
}
