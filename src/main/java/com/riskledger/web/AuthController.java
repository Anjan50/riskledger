package com.riskledger.web;

import com.riskledger.service.UserService;
import com.riskledger.web.Dtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@Tag(name = "Access")
public class AuthController {
    private final UserService users;

    public AuthController(UserService users) {
        this.users = users;
    }

    @PostMapping("/auth/login")
    @SecurityRequirements
    public UserService.Token login(@Valid @RequestBody LoginRequest request) {
        return users.login(request.username(), request.password());
    }

    @GetMapping("/auth/options")
    @SecurityRequirements
    @Operation(summary = "Which ways of signing in are available")
    public SignInOptions options() {
        return new SignInOptions(users.demoEnabled());
    }

    @PostMapping("/auth/demo")
    @SecurityRequirements
    @Operation(summary = "Get a read-only token without an account, where the demo is turned on")
    public UserService.Token demo() {
        return users.demo();
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@Valid @RequestBody UserRequest request) {
        var user = users.create(request.username(), request.password(), request.role());
        return new UserResponse(user.getId(), user.getUsername(), user.getRole());
    }
}
