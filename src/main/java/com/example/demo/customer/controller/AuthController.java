package com.example.demo.customer.controller;

import com.example.demo.customer.config.JwtUtil;
import com.example.demo.customer.entity.AppRole;
import com.example.demo.customer.entity.AppUser;
import com.example.demo.customer.entity.UserOrgAccess;
import com.example.demo.customer.repository.AppRoleRepository;
import com.example.demo.customer.repository.AppUserRepository;
import com.example.demo.customer.repository.UserOrgAccessRepository;
import com.example.demo.organization.entity.Organization;
import com.example.demo.organization.repository.OrganizationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    // ✅ Proper logger — replaces all System.out/err.println
    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final UserOrgAccessRepository userOrgAccessRepository;
    private final OrganizationRepository organizationRepository;
    private final AppRoleRepository appRoleRepository;

    public AuthController(AppUserRepository appUserRepository,
                          PasswordEncoder passwordEncoder,
                          JwtUtil jwtUtil,
                          UserOrgAccessRepository userOrgAccessRepository,
                          OrganizationRepository organizationRepository,
                          AppRoleRepository appRoleRepository) {
        this.appUserRepository       = appUserRepository;
        this.passwordEncoder         = passwordEncoder;
        this.jwtUtil                 = jwtUtil;
        this.userOrgAccessRepository = userOrgAccessRepository;
        this.organizationRepository  = organizationRepository;
        this.appRoleRepository       = appRoleRepository;
    }

    // ✅ /hash endpoint removed entirely — use PasswordHashUtil test class instead

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> payload) {
        try {
            String username = payload.get("username");
            String password = payload.get("password");

            // ✅ SLF4J logger with sanitized input — prevents log injection
            log.info("Login attempt for user: {}", sanitizeLog(username));

            AppUser user = appUserRepository.findByUsernameWithRole(username);
            if (user == null) {
                return ResponseEntity.status(401).body(Map.of("error", "Invalid credentials"));
            }

            if (user.getIsActive() != null && !user.getIsActive()) {
                return ResponseEntity.status(401).body(Map.of("error", "Account is inactive"));
            }

            if (!passwordEncoder.matches(password, user.getPassword())) {
                return ResponseEntity.status(401).body(Map.of("error", "Invalid credentials"));
            }

            List<UserOrgAccess> orgAccesses = userOrgAccessRepository
                    .findByUserIdAndIsActiveTrue(user.getUserId());

            List<Map<String, Object>> orgList = new ArrayList<>();

            organizationRepository.findById(user.getOrgId()).ifPresent(org -> {
                Map<String, Object> orgMap = new HashMap<>();
                orgMap.put("orgId",     org.getOrgId().toString());
                orgMap.put("orgName",   org.getOrgName());
                orgMap.put("orgCode",   org.getOrgCode());
                orgMap.put("role",      user.getAppRole() != null ? user.getAppRole().getRoleName() : "USER");
                orgMap.put("isPrimary", true);
                orgList.add(orgMap);
            });

            for (UserOrgAccess access : orgAccesses) {
                if (access.getOrgId().equals(user.getOrgId())) continue;

                organizationRepository.findById(access.getOrgId()).ifPresent(org -> {
                    Map<String, Object> orgMap = new HashMap<>();
                    orgMap.put("orgId",   org.getOrgId().toString());
                    orgMap.put("orgName", org.getOrgName());
                    orgMap.put("orgCode", org.getOrgCode());

                    String roleName = "USER";
                    if (access.getRoleId() != null) {
                        roleName = appRoleRepository.findById(access.getRoleId())
                                .map(AppRole::getRoleName)
                                .orElse("USER");
                    }
                    orgMap.put("role",      roleName);
                    orgMap.put("isPrimary", false);
                    orgList.add(orgMap);
                });
            }

            log.info("Login successful for user: {}, orgs: {}", sanitizeLog(username), orgList.size());

            if (orgList.size() == 1) {
                Map<String, Object> singleOrg = orgList.get(0);
                UUID orgId = UUID.fromString(singleOrg.get("orgId").toString());
                String token = jwtUtil.generateToken(user.getUserId(), orgId, user.getUsername());

                return ResponseEntity.ok(Map.of(
                        "requiresOrgSelection", false,
                        "token",    token,
                        "userId",   user.getUserId().toString(),
                        "orgId",    orgId.toString(),
                        "fullName", user.getFullName(),
                        "username", user.getUsername(),
                        "email",    user.getEmail() != null ? user.getEmail() : "",
                        "role",     singleOrg.get("role")
                ));
            }

            return ResponseEntity.ok(Map.of(
                    "requiresOrgSelection", true,
                    "userId",   user.getUserId().toString(),
                    "fullName", user.getFullName(),
                    "username", user.getUsername(),
                    "email",    user.getEmail() != null ? user.getEmail() : "",
                    "orgs",     orgList
            ));

        } catch (Exception e) {
            log.error("Login error: {}", e.getMessage());
            return ResponseEntity.status(500).body(Map.of("error", "Login failed"));
        }
    }

    @PostMapping("/select-org")
    public ResponseEntity<?> selectOrg(@RequestBody Map<String, String> payload) {
        try {
            UUID userUUID = UUID.fromString(payload.get("userId"));
            UUID orgUUID  = UUID.fromString(payload.get("orgId"));

            AppUser user = appUserRepository.findById(userUUID)
                    .orElseThrow(() -> new RuntimeException("User not found"));

            boolean hasAccess = orgUUID.equals(user.getOrgId()) ||
                    userOrgAccessRepository.existsByUserIdAndOrgIdAndIsActiveTrue(userUUID, orgUUID);

            if (!hasAccess) {
                return ResponseEntity.status(403).body(Map.of("error", "Access denied to this organization"));
            }

            String roleName = "USER";
            if (orgUUID.equals(user.getOrgId())) {
                roleName = user.getAppRole() != null ? user.getAppRole().getRoleName() : "USER";
            } else {
                Optional<UserOrgAccess> access = userOrgAccessRepository
                        .findByUserIdAndOrgId(userUUID, orgUUID);
                if (access.isPresent() && access.get().getRoleId() != null) {
                    roleName = appRoleRepository.findById(access.get().getRoleId())
                            .map(AppRole::getRoleName)
                            .orElse("USER");
                }
            }

            organizationRepository.findById(orgUUID)
                    .orElseThrow(() -> new RuntimeException("Organization not found"));

            String token = jwtUtil.generateToken(userUUID, orgUUID, user.getUsername());

            log.info("Org selected for user: {}, org: {}", userUUID, orgUUID);

            return ResponseEntity.ok(Map.of(
                    "token",    token,
                    "userId",   user.getUserId().toString(),
                    "orgId",    orgUUID.toString(),
                    "fullName", user.getFullName(),
                    "username", user.getUsername(),
                    "email",    user.getEmail() != null ? user.getEmail() : "",
                    "role",     roleName
            ));

        } catch (Exception e) {
            log.error("Select org error: {}", e.getMessage());
            return ResponseEntity.status(500).body(Map.of("error", "Failed to select organization"));
        }
    }

    // ✅ Strips newlines from any value before it hits the log
    private String sanitizeLog(String value) {
        if (value == null) return "null";
        return value.replaceAll("[\r\n\t]", "_");
    }
}