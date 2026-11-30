package com.ninimum.api.dto.payme;

import lombok.Data;

@Data
public class CreatePaymeCheckoutUrlParam {
    private Long order_id;
    private Long user_id;
    /** "web" = the ninimum.uz shop: Payme returns to the website instead of the app. */
    private String return_to;
}
