package com.miniecommerce.auth.app.port.outbound;


public interface RoleAssignmentRepositoryPort {

    void assignRole(Long userId, String roleCode);
}
