package com.flashsale.order.controller;

import com.flashsale.order.dto.request.ProductRequest;
import com.flashsale.order.dto.response.ProductResponse;
import com.flashsale.order.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
@Tag(name = "Products", description = "Product creation and lookup")
public class ProductController {

    private final ProductService productService;

    @PostMapping
    @Operation(
            summary = "Create a product",
            description = "Creates a product and seeds its real-time inventory counter in Redis.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(
                                    name = "Create product",
                                    value = """
                                            {
                                              "name": "iPhone 17",
                                              "price": 100000,
                                              "stock": 100,
                                              "saleStartTime": "2026-06-20T10:00:00",
                                              "saleEndTime": "2026-06-20T12:00:00"
                                            }
                                            """
                            )
                    )
            )
    )
    public ResponseEntity<ProductResponse> createProduct(@Valid @RequestBody ProductRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(productService.createProduct(request));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get product details", description = "Returns product metadata plus the live, Redis-backed available stock.")
    public ResponseEntity<ProductResponse> getProduct(@PathVariable Long id) {
        return ResponseEntity.ok(productService.getProduct(id));
    }
}
