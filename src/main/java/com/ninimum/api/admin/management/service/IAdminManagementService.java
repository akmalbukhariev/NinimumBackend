package com.ninimum.api.admin.management.service;

import com.ninimum.api.camelcase.CamelCaseMap;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

public interface IAdminManagementService {
    Map<String, Object> getOrders(String search, String status, int page, int pageSize);
    Map<String,Object> getFilteredOrders(String search,String status,String paymentStatus,String from,String to,int page,int pageSize);
    Map<String, Object> getOrder(long id);
    int updateOrderStatus(long id, Map<String, Object> body);

    Map<String, Object> getProducts(String search, Long categoryId, Boolean active, int page, int pageSize);
    Map<String, Object> getProduct(long id);
    java.util.List<com.ninimum.api.camelcase.CamelCaseMap> getProductPriceHistory(long id);
    int updateProduct(long id, Map<String, Object> body);
    /** TZ v14 "Narxlar": several products' prices in one save (same checks and price history as one product). */
    int updateRates(java.util.List<Map<String, Object>> items, String reason);
    int addProductImages(long id, List<MultipartFile> images) throws Exception;
    int addProductImageData(long id, Map<String, Object> body) throws Exception;
    int addProductImageBytes(long id, byte[] bytes, String fileName, String contentType) throws Exception;
    int deleteProductImage(long productId, long imageId);
    int deleteProduct(long id);

    List<CamelCaseMap> getCategories();
    String uploadCategoryImage(Map<String,Object> body) throws Exception;
    int createCategory(Map<String, Object> body);
    int updateCategory(long id, Map<String, Object> body);

    Map<String, Object> getCustomers(String search, Boolean active, int page, int pageSize);
    int updateCustomerStatus(long id, boolean active);

    Map<String, Object> getSubscriptions(String search, String status, int page, int pageSize);
    int updateSubscriptionStatus(long id, String status);
    List<CamelCaseMap> getTariffs();
    int createTariff(Map<String, Object> body);
    int updateTariff(long id, Map<String, Object> body);

    Map<String, Object> getDeliveryJobs(String status, int page, int pageSize);
    List<CamelCaseMap> getDeliveryWorkers();
    int updateDeliveryWorkerStatus(long id, String status);
    int resetDeliveryWorkerPassword(long id, String password);
    java.math.BigDecimal productBatchCost(long id);
    int deleteDeliveryWorker(long id);
    int updateDeliveryJob(long id, Map<String, Object> body);

    Map<String, Object> getReviews(String search, Boolean active, int page, int pageSize);
    int updateReviewActive(long id, boolean active);
    Map<String, Object> getQuestions(String search, String status, int page, int pageSize);
    Map<String,Object> getFilteredQuestions(String search,String status,String kind,int page,int pageSize);
    int answerQuestion(long id, String answer);
    int updateQuestionActive(long id, boolean active);

    List<CamelCaseMap> getPromotions();
    int createPromotion(Map<String, Object> body);
    int updatePromotion(long id, Map<String, Object> body);
    List<CamelCaseMap> getBanners();
    int replaceBanners(List<Map<String, Object>> body);
    String uploadBannerImage(Map<String,Object> body) throws Exception;
    List<CamelCaseMap> getCoupons();
    int createCoupon(Map<String, Object> body);
    int updateCoupon(long id, Map<String, Object> body);

    CamelCaseMap getSettings();
    int updateSettings(Map<String, Object> body);
    List<CamelCaseMap> getAdmins();
    int updateAdminStatus(long id, String status);
}
