package com.ninimum.api.product.variants;

import com.ninimum.api.common.BaseController;
import com.ninimum.api.common.Result;
import com.ninimum.api.common.VersionResponseResult;
import com.ninimum.api.warehouse.WarehouseException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/** Web admin: a product's colours / sizes (Mahsulotlar permission, like the other product paths). */
@Slf4j
@RestController
@RequestMapping("/ninimum/api/v1/admin/management/products/{id}/variants")
public class ProductVariantController extends BaseController {
    private final ProductVariants variants;
    public ProductVariantController(ProductVariants variants) { this.variants = variants; }

    @GetMapping
    public ResponseEntity<Object> list(@PathVariable long id) { return run(() -> variants.list(id)); }

    /** body {label, own_label}: own_label names the original product the first time. */
    @PostMapping
    public ResponseEntity<Object> add(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return run(() -> Map.of("product_id", variants.add(id, str(body.get("label")), str(body.get("own_label")))));
    }

    @PutMapping
    public ResponseEntity<Object> rename(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return run(() -> { variants.rename(id, str(body.get("label"))); return Map.of(); });
    }

    @DeleteMapping
    public ResponseEntity<Object> detach(@PathVariable long id) { return run(() -> { variants.detach(id); return Map.of(); }); }

    private static String str(Object v) { return v == null ? null : String.valueOf(v); }

    private ResponseEntity<Object> run(java.util.function.Supplier<Object> action) {
        try {
            return new ResponseEntity<>(setResult(Result.SUCCESS, action.get()), HttpStatus.OK);
        } catch (WarehouseException ex) {
            var response = new VersionResponseResult();
            response.setResultCode(ex.getMessage()); response.setResultMsg(ex.getMessage());
            return new ResponseEntity<>(response, HttpStatus.CONFLICT);
        } catch (Exception ex) {
            log.error("ProductVariantController", ex);
            return new ResponseEntity<>(setResult(Result.SERVER_ERROR), HttpStatus.OK);
        }
    }
}
