package com.ninimum.api.admin.management.service;

import com.ninimum.api.camelcase.CamelCaseMap;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

@Mapper
public interface AdminManagementMapper {
    List<CamelCaseMap> getOrders(@Param("search") String search, @Param("status") String status, @Param("paymentStatus") String paymentStatus, @Param("fromUtc") String fromUtc, @Param("toUtc") String toUtc, @Param("offset") int offset, @Param("pageSize") int pageSize);
    int countOrders(@Param("search") String search, @Param("status") String status, @Param("paymentStatus") String paymentStatus, @Param("fromUtc") String fromUtc, @Param("toUtc") String toUtc);
    List<CamelCaseMap> getOrderStatusHistory(@Param("id") long id);
    List<CamelCaseMap> getOrderStepHistory(@Param("id") long id);
    int addDeliveryTracking(@Param("id") long id, @Param("status") String status, @Param("message") String message);
    CamelCaseMap getOrder(@Param("id") long id);
    CamelCaseMap lockOrderState(@Param("id") long id);
    List<CamelCaseMap> getOrderPayments(@Param("id") long id);
    List<CamelCaseMap> getOrderItems(@Param("id") long id);
    int cancelOrder(@Param("id") long id, @Param("reason") String reason);
    int updateOrderStatus(@Param("id") long id, @Param("status") String status, @Param("paymentStatus") String paymentStatus);
    int syncDeliveryJobFromOrder(@Param("id") long id, @Param("status") String status);

    List<CamelCaseMap> getProducts(@Param("search") String search, @Param("categoryId") Long categoryId, @Param("active") Boolean active, @Param("offset") int offset, @Param("pageSize") int pageSize);
    int countProducts(@Param("search") String search, @Param("categoryId") Long categoryId, @Param("active") Boolean active);
    CamelCaseMap getProduct(@Param("id") long id);
    List<CamelCaseMap> getProductImages(@Param("id") long id);
    int clearProductBarcode(@org.apache.ibatis.annotations.Param("id") long id);
    int updateProduct(Map<String, Object> data);
    CamelCaseMap lockProductPrices(@Param("id") long id);
    int insertPriceHistory(Map<String,Object> data);
    java.util.List<CamelCaseMap> getPriceHistory(@Param("id") long id);
    int getMaxProductImageSortOrder(@Param("productId") long productId);
    int insertProductImage(@Param("productId") long productId, @Param("imageUrl") String imageUrl, @Param("sortOrder") int sortOrder);
    CamelCaseMap getProductImage(@Param("productId") long productId, @Param("imageId") long imageId);
    int deleteProductImage(@Param("productId") long productId, @Param("imageId") long imageId);
    int countProductOrderReferences(@Param("productId") long productId);
    int countProductReviewReferences(@Param("productId") long productId);
    int countProductQuestionReferences(@Param("productId") long productId);
    int deleteProductCartItems(@Param("productId") long productId);
    int deleteProductFavorites(@Param("productId") long productId);
    int deleteProductRecentlyViewed(@Param("productId") long productId);
    int deleteProductBanners(@Param("productId") long productId);
    int deleteProductImages(@Param("productId") long productId);
    int deleteProduct(@Param("productId") long productId);

    List<CamelCaseMap> getCategories();
    List<CamelCaseMap> lockCategories();
    int insertCategory(Map<String, Object> data);
    int updateCategory(Map<String, Object> data);

    List<CamelCaseMap> getCustomers(@Param("search") String search, @Param("active") Boolean active, @Param("offset") int offset, @Param("pageSize") int pageSize);
    int countCustomers(@Param("search") String search, @Param("active") Boolean active);
    int updateCustomerStatus(@Param("id") long id, @Param("active") boolean active);

    List<CamelCaseMap> getSubscriptions(@Param("search") String search, @Param("status") String status, @Param("offset") int offset, @Param("pageSize") int pageSize);
    int countSubscriptions(@Param("search") String search, @Param("status") String status);
    int updateSubscriptionStatus(@Param("id") long id, @Param("status") String status);
    List<CamelCaseMap> getTariffs();
    int insertTariff(Map<String, Object> data);
    int updateTariff(Map<String, Object> data);

    int syncPaidOrders();
    List<CamelCaseMap> getDeliveryJobs(@Param("status") String status, @Param("offset") int offset, @Param("pageSize") int pageSize);
    int countDeliveryJobs(@Param("status") String status);
    List<CamelCaseMap> getDeliveryWorkers();
    int updateDeliveryWorkerStatus(@Param("id") long id, @Param("status") String status);
    int countDeliveryJobsForWorker(@Param("id") long id);
    int countDeliveryTrackingForWorker(@Param("id") long id);
    int updateDeliveryWorkerPassword(@Param("id") long id, @Param("passwordHash") String passwordHash);
    int deleteDeliveryWorker(@Param("id") long id);
    int updateDeliveryJob(Map<String, Object> data);
    int syncOrderFromDeliveryJob(@Param("id") long id);

    List<CamelCaseMap> getReviews(@Param("search") String search, @Param("active") Boolean active, @Param("offset") int offset, @Param("pageSize") int pageSize);
    int countReviews(@Param("search") String search, @Param("active") Boolean active);
    int updateReviewActive(@Param("id") long id, @Param("active") boolean active);
    List<CamelCaseMap> getQuestions(@Param("search") String search, @Param("status") String status, @Param("kind") String kind, @Param("offset") int offset, @Param("pageSize") int pageSize);
    int countQuestions(@Param("search") String search, @Param("status") String status, @Param("kind") String kind);
    int answerQuestion(@Param("id") long id, @Param("answer") String answer);
    int updateQuestionActive(@Param("id") long id, @Param("active") boolean active);

    List<CamelCaseMap> getPromotions();
    int insertPromotion(Map<String, Object> data);
    int updatePromotion(Map<String, Object> data);
    List<CamelCaseMap> getBanners();
    int clearBanners();
    int insertBanner(@Param("productId") long productId, @Param("bannerImage") String bannerImage, @Param("sortOrder") int sortOrder);
    List<CamelCaseMap> getCoupons();
    int insertCoupon(Map<String, Object> data);
    int updateCoupon(Map<String, Object> data);

    CamelCaseMap getSettings();
    int updateSettings(Map<String, Object> data);
    List<CamelCaseMap> getAdmins();
    int updateAdminStatus(@Param("id") long id, @Param("status") String status);
}
