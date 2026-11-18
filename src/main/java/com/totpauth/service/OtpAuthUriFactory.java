package com.totpauth.service;

import com.totpauth.domain.TotpAlgorithm;
import com.totpauth.domain.TotpAccount;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Builds Key Uri Format (`otpauth://totp/...`) enrollment URIs. */
@Component
public class OtpAuthUriFactory {

    public String create(TotpAccount account, String base32Secret) {
        String issuer = account.getIssuer();
        String label = encode(issuer) + ":" + encode(account.getName());
        return "otpauth://totp/" + label
                + "?secret=" + encode(base32Secret)
                + "&issuer=" + encode(issuer)
                + "&algorithm=" + account.getAlgorithm().name()
                + "&digits=" + account.getDigits()
                + "&period=" + account.getPeriodSeconds();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
