package com.officekind.quotes.customer.repository;

import com.officekind.quotes.customer.entity.TcType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TcTypeRepository extends JpaRepository<TcType, UUID> {

    // Find by ID with tenant_id filtering
    Optional<TcType> findByTypeIdAndTenantId(UUID typeId, String tenantId);

    // Find by type name
    Optional<TcType> findByTypeNameAndTenantId(String typeName, String tenantId);

    // Find all types for an organization
    List<TcType> findByTenantId(String tenantId);

    // Check existence
    boolean existsByTypeNameAndTenantId(String typeName, String tenantId);

    // Count types
    long countByTenantId(String tenantId);
}