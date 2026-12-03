package com.officekind.quotes.customer.repository;

import com.officekind.quotes.customer.entity.TcTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TcTemplateRepository extends JpaRepository<TcTemplate, UUID> {

    // Find by ID with tenant_id filtering
    Optional<TcTemplate> findByTemplateIdAndTenantId(UUID templateId, String tenantId);

    // Find by template name
    Optional<TcTemplate> findByTemplateNameAndTenantId(String templateName, String tenantId);
    List<TcTemplate> findByTemplateNameContainingIgnoreCaseAndTenantId(String templateName, String tenantId);

    // Find all templates for an organization
    List<TcTemplate> findByTenantId(String tenantId);

    // Find active templates only
    List<TcTemplate> findByTenantIdAndIsActiveTrue(String tenantId);

    // Check existence
    boolean existsByTemplateNameAndTenantId(String templateName, String tenantId);

    // Count templates
    long countByTenantId(String tenantId);
    long countByTenantIdAndIsActiveTrue(String tenantId);

    // Custom query to find templates with specific term
    @Query("SELECT DISTINCT t FROM TcTemplate t " +
            "JOIN t.templateItems item " +
            "WHERE t.tenantId = :tenantId AND item.term.termId = :termId")
    List<TcTemplate> findTemplatesContainingTerm(
            @Param("tenantId") String tenantId,
            @Param("termId") UUID termId
    );

    @Query("SELECT t FROM TcTemplate t LEFT JOIN FETCH t.templateItems ti LEFT JOIN FETCH ti.term term LEFT JOIN FETCH term.tcType WHERE t.templateId = :templateId AND t.tenantId = :tenantId")
    Optional<TcTemplate> findByTemplateIdAndTenantIdWithItems(@Param("templateId") UUID templateId, @Param("tenantId") String tenantId);

    @Query("SELECT t FROM TcTemplate t LEFT JOIN FETCH t.templateItems ti LEFT JOIN FETCH ti.term term LEFT JOIN FETCH term.tcType WHERE t.tenantId = :tenantId")
    List<TcTemplate> findByTenantIdWithItems(@Param("tenantId") String tenantId);
}