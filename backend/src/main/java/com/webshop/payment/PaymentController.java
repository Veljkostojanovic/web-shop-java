package com.webshop.payment;

import com.webshop.JWT.UserPrincipal;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/orders/{orderId}/checkout")
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping
    public ResponseEntity<CheckoutResponse> startCheckout(@PathVariable @Positive Long orderId,
                                                          @AuthenticationPrincipal UserPrincipal user) {
        return ResponseEntity.ok(paymentService.startCheckout(orderId, user.getId()));
    }
}