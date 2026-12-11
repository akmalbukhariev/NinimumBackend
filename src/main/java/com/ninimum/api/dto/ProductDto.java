package com.ninimum.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class ProductDto {
    private Long id;
    private Long category_id;
    private String name;
    private String short_description;
    private String description;
    private String storage_temperature;
    private String ingredients;
    private String age_range;
    private Integer shelf_life_days;
    private String sku;
    private String barcode;
    private String brand;
    private Double price;
    private Double subscription_price;
    private Integer stock_quantity;
    /** Variants (colour / size): the group they share (null = no variants) and this one's name, e.g. "Ko'k". */
    private Long variant_group_id;
    private String variant_label;
    private Double weight_gram;
    private Boolean is_active;
    private Boolean is_featured;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime created_at;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updated_at;
}