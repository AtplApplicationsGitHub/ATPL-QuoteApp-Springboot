package com.officekind.quotes.platform;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/** A tenant user, as platform-service knows them. Read only; this service owns no users. */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class PlatformUser {
    private UUID id;
    private String email;
    private String displayName;
    /** One of the platform's roles: SUPER_ADMIN, ADMIN, HR_MANAGER, MANAGER, EMPLOYEE, MEMBER, VIEWER. */
    private String role;
    private String status;
}
