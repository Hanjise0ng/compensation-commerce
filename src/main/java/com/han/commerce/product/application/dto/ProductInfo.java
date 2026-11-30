package com.han.commerce.product.application.dto;

import com.han.commerce.common.domain.Money;
import com.han.commerce.product.domain.Product;

public record ProductInfo(Long id, String name, Money price) {

    public static ProductInfo from(Product product) {
        return new ProductInfo(product.getId(), product.getName(), product.getPrice());
    }

}