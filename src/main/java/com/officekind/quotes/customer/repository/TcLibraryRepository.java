package com.officekind.quotes.customer.repository;

import com.officekind.quotes.customer.entity.TcLibrary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.UUID;
import java.util.List;
import java.util.Optional;

@Repository
public interface TcLibraryRepository extends JpaRepository<TcLibrary, UUID> {

    // Find by ID with tenant_id filtering
    Optional<TcLibrary> findByTermIdAndTenantId(UUID termId, String tenantId);

    // Find all terms for an organization
    List<TcLibrary> findByTenantId(String tenantId);

    // Find by type
    List<TcLibrary> findByTcType_TypeIdAndTenantId(UUID typeId, String tenantId);
    List<TcLibrary> findByTcType_TypeNameAndTenantId(String typeName, String tenantId);

    // Find by text content
    List<TcLibrary> findByTermTextContainingIgnoreCaseAndTenantId(String searchText, String tenantId);

    // Find ordered by sort_order
    List<TcLibrary> findByTenantIdOrderBySortOrderAsc(String tenantId);
    List<TcLibrary> findByTcType_TypeIdAndTenantIdOrderBySortOrderAsc(UUID typeId, String tenantId);

    // Count terms
    long countByTenantId(String tenantId);
    long countByTcType_TypeIdAndTenantId(UUID typeId, String tenantId);

    @Query("SELECT t FROM TcLibrary t LEFT JOIN FETCH t.tcType WHERE t.tenantId = :tenantId ORDER BY t.sortOrder ASC")
    List<TcLibrary> findByTenantIdWithTypeOrderBySortOrderAsc(@Param("tenantId") String tenantId);
}