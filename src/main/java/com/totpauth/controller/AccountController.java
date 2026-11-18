package com.totpauth.controller;

import com.totpauth.dto.AccountResponse;
import com.totpauth.dto.CreateAccountRequest;
import com.totpauth.dto.CreateAccountResponse;
import com.totpauth.dto.CurrentCodeResponse;
import com.totpauth.dto.VerifyRequest;
import com.totpauth.dto.VerifyResponse;
import com.totpauth.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    public ResponseEntity<CreateAccountResponse> create(@Valid @RequestBody CreateAccountRequest request) {
        CreateAccountResponse created = accountService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    public List<AccountResponse> list() {
        return accountService.findAll();
    }

    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable UUID id) {
        return accountService.find(id);
    }

    @GetMapping("/{id}/code")
    public CurrentCodeResponse currentCode(@PathVariable UUID id) {
        return accountService.currentCode(id);
    }

    @PostMapping("/{id}/verify")
    public VerifyResponse verify(@PathVariable UUID id, @Valid @RequestBody VerifyRequest request,
                                 HttpServletRequest httpRequest) {
        return accountService.verify(id, request.code(), httpRequest.getRemoteAddr());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        accountService.delete(id);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }
}
