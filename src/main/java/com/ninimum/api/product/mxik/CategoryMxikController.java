package com.ninimum.api.product.mxik;

import com.ninimum.api.common.BaseController;
import com.ninimum.api.common.Result;
import com.ninimum.api.common.VersionResponseResult;
import com.ninimum.api.warehouse.WarehouseException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

/** Web admin Kategoriyalar: MXIK groups of a category (Kategoriyalar permission). */
@Slf4j
@RestController
@RequestMapping("/ninimum/api/v1/admin/management/categories")
public class CategoryMxikController extends BaseController {
    private final CategoryMxik mxik;
    public CategoryMxikController(CategoryMxik mxik) { this.mxik = mxik; }

    @GetMapping("/mxik-groups")
    public ResponseEntity<Object> search(@RequestParam(required = false) String keyword) { return run(() -> mxik.search(keyword)); }

    @GetMapping("/{id}/mxik-groups")
    public ResponseEntity<Object> list(@PathVariable long id) { return run(() -> mxik.list(id)); }

    /** body {prefixes:["04014001006", ...]} replaces the category's groups. */
    @PutMapping("/{id}/mxik-groups")
    public ResponseEntity<Object> save(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return run(() -> { Object p = body.get("prefixes"); mxik.save(id, p instanceof List ? (List<?>) p : List.of()); return Map.of(); });
    }

    private ResponseEntity<Object> run(java.util.function.Supplier<Object> action) {
        try {
            return new ResponseEntity<>(setResult(Result.SUCCESS, action.get()), HttpStatus.OK);
        } catch (WarehouseException ex) {
            var response = new VersionResponseResult();
            response.setResultCode(ex.getMessage()); response.setResultMsg(ex.getMessage());
            return new ResponseEntity<>(response, HttpStatus.CONFLICT);
        } catch (Exception ex) {
            log.error("CategoryMxikController", ex);
            return new ResponseEntity<>(setResult(Result.SERVER_ERROR), HttpStatus.OK);
        }
    }
}
