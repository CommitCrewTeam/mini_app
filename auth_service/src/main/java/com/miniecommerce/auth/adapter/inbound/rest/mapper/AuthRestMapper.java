package com.miniecommerce.auth.adapter.inbound.rest.mapper;

import com.miniecommerce.auth.adapter.inbound.rest.dto.LoginRequest;
import com.miniecommerce.auth.adapter.inbound.rest.dto.LoginResponse;
import com.miniecommerce.auth.adapter.inbound.rest.dto.RefreshTokenRequest;
import com.miniecommerce.auth.adapter.inbound.rest.dto.RegisterRequest;
import com.miniecommerce.auth.adapter.inbound.rest.dto.RegisterResponse;
import com.miniecommerce.auth.app.command.LoginCommand;
import com.miniecommerce.auth.app.command.RefreshTokenCommand;
import com.miniecommerce.auth.app.command.RegisterCommand;
import com.miniecommerce.auth.app.result.LoginResult;
import com.miniecommerce.auth.domain.Auth;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface AuthRestMapper {

    @Mapping(target = "rawPassword", source = "password")
    RegisterCommand toRegisterCommand(RegisterRequest request);

    RegisterResponse toRegisterResponse(Auth auth);

    @Mapping(target = "rawPassword", source = "password")
    LoginCommand toLoginCommand(LoginRequest request);

    @Mapping(target = "accessToken", source = "accessToken")
    @Mapping(target = "tokenType", constant = "Bearer")
    @Mapping(target = "userId", source = "auth.id")
    @Mapping(target = "username", source = "auth.username")
    @Mapping(target = "refreshToken", source = "refreshToken")
    LoginResponse toLoginResponse(LoginResult result);

    RefreshTokenCommand toRefreshTokenCommand(RefreshTokenRequest request);
}
