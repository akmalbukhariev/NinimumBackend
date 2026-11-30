package com.ninimum.api.param;

import lombok.Data;

@Data
public class CreateTariffCheckoutParam {
    private Long userId;
    private Long tariffId;
    /** "web" = the ninimum.uz shop: Payme returns to the website instead of the app. */
    private String returnTo;
}
