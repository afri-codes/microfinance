package tz.com.microfinace.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.auth.entities.Permission;
import tz.com.microfinace.auth.entities.PermissionScope;

import java.util.UUID;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class PermissionResponse {
    private UUID id;
    private String code;
    private String name;
    private String description;
    private PermissionScope scope;

    public static PermissionResponse from(Permission p) {
        return new PermissionResponse(p.getId(), p.getCode(), p.getName(), p.getDescription(), p.getScope());
    }
}
