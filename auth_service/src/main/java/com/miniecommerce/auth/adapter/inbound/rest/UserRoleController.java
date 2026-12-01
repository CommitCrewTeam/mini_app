package com.miniecommerce.auth.adapter.inbound.rest;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.miniecommerce.auth.adapter.inbound.rest.dto.AddRoleRequest;
import com.miniecommerce.auth.app.command.AssignRoleCommand;
import com.miniecommerce.auth.app.port.inbound.AssignRoleUseCase;
import com.miniecommerce.auth.app.port.inbound.ListUsersUseCase;
import com.miniecommerce.auth.app.result.AuthUserResult;
import com.miniecommerce.common.response.ApiResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserRoleController {

  private final AssignRoleUseCase assignRoleUseCase;
  private final ListUsersUseCase listUsersUseCase;

  @GetMapping
  @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
  public ResponseEntity<ApiResponse<List<AuthUserResult>>> listUsers() {
    return ResponseEntity.ok(ApiResponse.success(listUsersUseCase.listUsers()));
  }

  @PostMapping("/{userId}/roles")
  @PreAuthorize(
      "(hasRole('SUPER_ADMIN') and #p1.roleCode == 'ROLE_ADMIN')"
          + " or (hasRole('ADMIN') and #p1.roleCode == 'ROLE_STAFF')")
  public ResponseEntity<ApiResponse<Void>> addRole(
      @PathVariable UUID userId, @Valid @RequestBody AddRoleRequest request) {
    assignRoleUseCase.assign(new AssignRoleCommand(userId, request.roleCode()));
    return ResponseEntity.ok(ApiResponse.success(null, "Role assigned successfully"));
  }
}
