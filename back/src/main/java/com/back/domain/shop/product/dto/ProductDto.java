package com.back.domain.shop.product.dto;

import com.back.domain.shop.product.entity.Product;

public record ProductDto(long id, String code, String name, long price) {
    public ProductDto(Product product) {
        this(product.getId(), product.getCode(), product.getName(), product.getPrice());
    }
}
