package com.partnr.property.repository;

import com.partnr.property.entity.Property;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

@Repository
public interface PropertyRepository extends JpaRepository<Property, Long> {

    /**
     * Optimistic locking update: only updates if current version matches.
     * Returns number of rows affected (1 = success, 0 = version conflict).
     */
    @Modifying
    @Query("""
            UPDATE Property p
            SET p.price = :price,
                p.version = :newVersion,
                p.updatedAt = :updatedAt
            WHERE p.id = :id
              AND p.version = :expectedVersion
            """)
    int updateWithOptimisticLock(
            @Param("id") Long id,
            @Param("price") BigDecimal price,
            @Param("expectedVersion") int expectedVersion,
            @Param("newVersion") int newVersion,
            @Param("updatedAt") Instant updatedAt
    );

    /**
     * Cross-region replication update: applies event from the other region.
     * Only updates if the incoming version is greater (newer).
     */
    @Modifying
    @Query("""
            UPDATE Property p
            SET p.price = :price,
                p.version = :version,
                p.updatedAt = :updatedAt
            WHERE p.id = :id
              AND p.version < :version
            """)
    int replicateUpdate(
            @Param("id") Long id,
            @Param("price") BigDecimal price,
            @Param("version") int version,
            @Param("updatedAt") Instant updatedAt
    );
}
