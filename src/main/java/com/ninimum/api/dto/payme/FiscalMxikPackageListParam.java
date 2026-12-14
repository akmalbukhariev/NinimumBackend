package com.ninimum.api.dto.payme;

import com.ninimum.api.param.PageSizeParam;
import lombok.Data;

@Data
public class FiscalMxikPackageListParam extends PageSizeParam {

    private String keyword;
    private Long mxikId;
    /** Web admin product form: show only the MXIK groups of this category (ignored when it has none). */
    private Long categoryId;
}
