package tz.com.microfinace.tenant.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A person who gets an administrator account when the tenant is activated. */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class TenantAdministrator {
    @Column(name = "name", nullable = false, length = 200)
    private String name;
    @Column(name = "email", nullable = false)
    private String email;
    @Column(name = "phone", length = 30)
    private String phone;
}
