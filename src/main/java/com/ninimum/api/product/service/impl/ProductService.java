package com.ninimum.api.product.service.impl;

import com.ninimum.api.camelcase.CamelCaseMap;
import com.ninimum.api.common.Converter;
import com.ninimum.api.dto.ProductCategoryDto;
import com.ninimum.api.dto.ProductDto;
import com.ninimum.api.dto.ProductImageDto;
import com.ninimum.api.dto.payme.FiscalMxikPackageListParam;
import com.ninimum.api.file.service.impl.FileService;
import com.ninimum.api.param.*;
import com.ninimum.api.product.service.IProductService;
import com.ninimum.api.product.service.ProductMapper;
import com.ninimum.api.response.ProductResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ProductService implements IProductService {

    private final ProductMapper productMapper;

    private static long normalizeBrowsingUserId(Long userId) {
        return userId != null && userId > 0 ? userId : 0L;
    }
    private final FileService fileService;
    private final com.ninimum.api.warehouse.WarehouseService warehouse;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ninimum.api.product.mxik.CategoryMxik categoryMxik;

    @Value("${file.access.url}")
    private String fileAccessUrl;

    @Override
    @Transactional(rollbackFor=Exception.class)
    public int createProduct(AddProductParam param, List<MultipartFile> images) throws Exception {
        if (param == null) {
            throw new Exception("Product data is required");
        }

        com.ninimum.api.product.validation.ProductMetadata.normalize(param);

        if (param.getFiscal_mxik_package_id() == null) {
            throw new Exception("Fiscal MXIK package must be selected");
        }

        if (param.getVat_percent() == null
                || param.getVat_percent() < 0
                || param.getVat_percent() > 100) {

            throw new Exception(
                    "VAT percentage must be between 0 and 100"
            );
        }

        int fiscalPackageCount =
                productMapper.countFiscalMxikPackageById(
                        param.getFiscal_mxik_package_id()
                );

        if (fiscalPackageCount == 0) {
            throw new Exception(
                    "Selected fiscal MXIK package does not exist"
            );
        }

        // The selling price comes from the first Kirim (prixod) when the warehouse is on; until then the product
        // has price 0 and no stock, so the shop doesn't list it and orders refuse it.
        if (param.getPrice() == null || param.getPrice() < 0) {
            if (!warehouse.isEnabled()) throw new Exception("Product price is required");
            param.setPrice(0d);
        }
        if (warehouse.isEnabled()) {
            if (param.getStock_quantity() != null && param.getStock_quantity() != 0)
                throw new com.ninimum.api.warehouse.WarehouseException("WAREHOUSE_USE_RECEIPTS");
            param.setStock_quantity(0);
        }
        param.setBarcode(warehouse.productBarcode(param.getBarcode(), null));
        int productResult = productMapper.insertProduct(param);

        if (productResult == 0) {
            return 0;
        }

        Long productId = productMapper.getLastInsertId();
        param.setId(productId);

        if (productId == null) {
            return 0;
        }

        if (categoryMxik != null) categoryMxik.learn(productId);
        warehouse.recordChange(productId, 0, "OPENING", "PRODUCT-"+productId,
                com.ninimum.api.warehouse.WarehouseService.actor(), "New product", "opening:"+productId);
        if (images != null && !images.isEmpty()) {

            List<ProductImageParam> imageParams = new ArrayList<>();

            for (int i = 0; i < images.size(); i++) {
                String savedFileName = fileService.saveProductImage(images.get(i));

                ProductImageParam imageParam = new ProductImageParam();
                imageParam.setImage_url(savedFileName);
                imageParam.setSort_order(i + 1);

                imageParams.add(imageParam);
            }

            param.setImages(imageParams);
            productMapper.insertProductImages(param);
        }

        return productResult;
    }

    @Override
    public List<CamelCaseMap> getFiscalMxikList(FiscalMxikPackageListParam param) throws Exception {

        if (param == null) {
            param = new FiscalMxikPackageListParam();
        }

        if (param.getPageSize() <= 0) {
            param.setPageSize(50);
        }

        if (param.getPageSize() > 100) {
            param.setPageSize(100);
        }

        if (param.getOffset() < 0) {
            param.setOffset(0);
        }

        if (param.getKeyword() != null) {
            param.setKeyword(param.getKeyword().trim());
        }

        param.setCategoryId(categoryMxik == null ? null : categoryMxik.filterFor(param.getCategoryId()));
        return productMapper.getFiscalMxikList(param);
    }

    @Override
    public List<CamelCaseMap> getFiscalMxikPackageList(FiscalMxikPackageListParam param) throws Exception {

        if (param == null) {
            param = new FiscalMxikPackageListParam();
        }

        if (param.getPageSize() <= 0) {
            param.setPageSize(20);
        }

        if (param.getPageSize() > 100) {
            param.setPageSize(100);
        }

        if (param.getOffset() < 0) {
            param.setOffset(0);
        }

        if (param.getKeyword() != null) {
            param.setKeyword(param.getKeyword().trim());
        }

        return productMapper.getFiscalMxikPackageList(param);
    }

    @Override
    public List<ProductCategoryDto> getProductCategoryList() throws Exception {
        List<ProductCategoryDto> categories = this.productMapper.getProductCategoryList();
        for (ProductCategoryDto category : categories) {
            String image = category.getCategoryImageUrl();
            if (image != null && !image.trim().isEmpty()
                    && !image.startsWith("https://") && !image.startsWith("http://")) {
                category.setCategoryImageUrl(fileAccessUrl.replaceAll("/+$", "") + "/" + image.replaceAll("^/+", ""));
            }
        }
        return visibleCategories(categories, this.productMapper.getStockedCategoryIds());
    }

    /**
     * TZ v14: the shop hides a category with nothing to buy: kept when it, or one of its subcategories, has an active
     * product in stock. A category that is its own parent (old data) counts as top level.
     */
    static List<ProductCategoryDto> visibleCategories(List<ProductCategoryDto> all, List<Long> stocked) {
        var withGoods = new java.util.HashSet<Long>(stocked == null ? List.of() : stocked);
        var parentOf = new java.util.HashMap<Long, Long>();
        for (var c : all) if (c.getParentId() != null && !c.getParentId().equals(c.getCategoryId())) parentOf.put(c.getCategoryId(), c.getParentId());
        var keep = new java.util.HashSet<Long>();
        for (Long id : withGoods) {
            var seen = new java.util.HashSet<Long>();
            for (Long current = id; current != null && seen.add(current); current = parentOf.get(current)) keep.add(current);
        }
        var out = new java.util.ArrayList<ProductCategoryDto>();
        for (var c : all) if (keep.contains(c.getCategoryId())) out.add(c);
        return out;
    }

    @Override
    public List<ProductResponse> getProductList(ProductListParam param) throws Exception {

        if (param == null) {
            param = new ProductListParam();
        }

        param.setUser_id(normalizeBrowsingUserId(param.getUser_id()));

        if (param.getPageSize() <= 0) {
            param.setPageSize(10);
        }

        if (param.getOffset() < 0) {
            param.setOffset(0);
        }

        param.setCategoryIds(null);
        if (param.isInclude_subcategories() && param.getCategory_id() != null) {
            List<Long> ids = com.ninimum.api.product.service.CategoryTree.descendants(
                    param.getCategory_id(), productMapper.getProductCategoryList());
            if (ids.isEmpty()) return java.util.Collections.emptyList();
            param.setCategoryIds(ids);
        }
        List<CamelCaseMap> camProducts = this.productMapper.getProductList(param);
        List<ProductResponse> products = Converter.mapToDtoList(camProducts, ProductResponse.class);

        for (ProductResponse product : products) {

            List<CamelCaseMap> mapList = this.productMapper.getProductImages(product.getId());
            List<ProductImageDto> images = Converter.mapToDtoList(mapList, ProductImageDto.class);

            for (ProductImageDto image : images) {
                if (image.getImage_url() != null && !image.getImage_url().isEmpty()) {
                    image.setImage_url(fileAccessUrl + "/" + image.getImage_url());
                }
            }

            product.setImages(images);
        }

        return products;
    }

    @Override
    public ProductResponse getProductDetail(ProductDetailParam param) throws Exception {

        if (param == null) {
            param = new ProductDetailParam();
        }

        param.setUser_id(normalizeBrowsingUserId(param.getUser_id()));

        CamelCaseMap camProduct = this.productMapper.getProductDetail(param);

        if (camProduct == null) {
            return null;
        }

        ProductResponse product = camProduct.toObject(ProductResponse.class);

        List<CamelCaseMap> mapList = this.productMapper.getProductImages(product.getId());
        List<ProductImageDto> images = Converter.mapToDtoList(mapList, ProductImageDto.class);

        for (ProductImageDto image : images) {
            if (image.getImage_url() != null && !image.getImage_url().isEmpty()) {
                image.setImage_url(fileAccessUrl + "/" + image.getImage_url());
            }
        }

        product.setImages(images);

        if (product.getVariant_group_id() != null) {
            var variants = new java.util.ArrayList<java.util.Map<String, Object>>();
            for (CamelCaseMap row : this.productMapper.getProductVariants(product.getVariant_group_id())) {
                var v = new java.util.LinkedHashMap<String, Object>(row);
                Object image = v.get("image_url") != null ? v.get("image_url") : v.get("imageUrl");
                if (image != null && !String.valueOf(image).isEmpty() && !String.valueOf(image).startsWith("http"))
                    v.put("image_url", fileAccessUrl + "/" + image);
                variants.add(v);
            }
            product.setVariants(variants);
        }

        return product;
    }

    @Override
    public List<ProductResponse> getSimilarProductList(SimilarProductListParam param) throws Exception {

        if (param == null) {
            param = new SimilarProductListParam();
        }

        param.setUser_id(normalizeBrowsingUserId(param.getUser_id()));

        if (param.getPageSize() <= 0) {
            param.setPageSize(10);
        }

        if (param.getOffset() < 0) {
            param.setOffset(0);
        }

        List<CamelCaseMap> camProducts = this.productMapper.getSimilarProductList(param);
        List<ProductResponse> products = Converter.mapToDtoList(camProducts, ProductResponse.class);

        for (ProductResponse product : products) {

            List<CamelCaseMap> mapList = this.productMapper.getProductImages(product.getId());
            List<ProductImageDto> images = Converter.mapToDtoList(mapList, ProductImageDto.class);

            for (ProductImageDto image : images) {
                if (image.getImage_url() != null && !image.getImage_url().isEmpty()) {
                    image.setImage_url(fileAccessUrl + "/" + image.getImage_url());
                }
            }

            product.setImages(images);
        }

        return products;
    }

    @Override
    public List<ProductResponse> searchProductList(SearchProductParam param) throws Exception {

        if (param == null) {
            param = new SearchProductParam();
        }

        param.setUser_id(normalizeBrowsingUserId(param.getUser_id()));

        if (param.getPageSize() <= 0) {
            param.setPageSize(10);
        }

        if (param.getOffset() < 0) {
            param.setOffset(0);
        }

        List<CamelCaseMap> camProducts = this.productMapper.searchProductList(param);
        List<ProductResponse> products = Converter.mapToDtoList(camProducts, ProductResponse.class);

        for (ProductResponse product : products) {

            List<CamelCaseMap> mapList = this.productMapper.getProductImages(product.getId());
            List<ProductImageDto> images = Converter.mapToDtoList(mapList, ProductImageDto.class);

            for (ProductImageDto image : images) {
                if (image.getImage_url() != null && !image.getImage_url().isEmpty()) {
                    image.setImage_url(fileAccessUrl + "/" + image.getImage_url());
                }
            }

            product.setImages(images);
        }

        return products;
    }

    @Override
    public List<ProductDto> getRecommendedProductList(ProductRecommendParam param) throws Exception {
        return this.productMapper.getRecommendedProductList(param);
    }

    @Override
    public List<ProductDto> getPopularProductList() throws Exception {
        return this.productMapper.getPopularProductList();
    }

    @Override
    public ProductCategoryDto getProductCategoryDetail(ProductCategoryDetailParam param) throws Exception {
        return this.productMapper.getProductCategoryDetail(param);
    }

    @Override
    public List<ProductDto> getProductFilterList(ProductFilterParam param) throws Exception {
        return this.productMapper.getProductFilterList(param);
    }
}