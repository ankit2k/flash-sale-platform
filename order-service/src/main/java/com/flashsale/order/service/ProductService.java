package com.flashsale.order.service;

import com.flashsale.order.dto.request.ProductRequest;
import com.flashsale.order.dto.response.ProductResponse;
import com.flashsale.order.entity.Product;
import com.flashsale.order.exception.ResourceNotFoundException;
import com.flashsale.order.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final InventoryService inventoryService;

    @Transactional
    public ProductResponse createProduct(ProductRequest request) {
        Product product = Product.builder()
                .name(request.getName())
                .price(request.getPrice())
                .stock(request.getStock())
                .saleStartTime(request.getSaleStartTime())
                .saleEndTime(request.getSaleEndTime())
                .build();
        product = productRepository.save(product);

        // Seed the real-time Redis counter that will arbitrate concurrent reservations.
        inventoryService.initializeStock(product.getId(), product.getStock());

        log.info("Created product {} '{}' with stock {} for sale window [{}, {}]",
                product.getId(), product.getName(), product.getStock(), product.getSaleStartTime(), product.getSaleEndTime());

        return ProductResponse.from(product, product.getStock());
    }

    @Transactional(readOnly = true)
    public ProductResponse getProduct(Long id) {
        Product product = findProductOrThrow(id);
        int liveStock = inventoryService.getAvailableStock(id);
        return ProductResponse.from(product, liveStock);
    }

    @Transactional(readOnly = true)
    public Product findProductOrThrow(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
    }
}
