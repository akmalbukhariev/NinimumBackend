package com.ninimum.api.warehouse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ninimum.api.camelcase.CamelCaseMap;
import com.ninimum.api.dto.payme.PaymeRequest;
import com.ninimum.api.payment.service.IPaymeService;
import com.ninimum.api.payment.service.PaymeMapper;
import com.ninimum.api.payment.service.impl.PaymeService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in destructive fixture, restricted to an isolated database named warehouse_test. */
@EnabledIfSystemProperty(named="warehouse.test.jdbc",matches=".*")
class WarehouseIntegrationTest {
    DriverManagerDataSource ds;
    JdbcTemplate jdbc;
    WarehouseService service;
    TransactionTemplate tx;
    DataSourceTransactionManager transactions;
    @SuppressWarnings("unchecked") private <T> T proxy(T target) {
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(transactions,new AnnotationTransactionAttributeSource()));
        return (T)proxy.getProxy();
    }
    @BeforeEach void setup() {
        String url=System.getProperty("warehouse.test.jdbc");
        if (!url.matches("jdbc:mariadb://127\\.0\\.0\\.1:[0-9]+/warehouse_test"))
            throw new IllegalArgumentException("Only isolated loopback warehouse_test is permitted");
        ds=new DriverManagerDataSource(url,"root","");
        jdbc=new JdbcTemplate(ds);
        jdbc.execute("SET FOREIGN_KEY_CHECKS=0");
        for (String table: List.of("warehouse_receipt_counts","warehouse_receipt_items","warehouse_stock_movements","warehouse_receipts","warehouse_locations","warehouse_schema","payments","order_items","delivery_jobs","orders","products"))
            jdbc.execute("DROP TABLE IF EXISTS "+table);
        jdbc.execute("SET FOREIGN_KEY_CHECKS=1");
        jdbc.execute("CREATE TABLE products(id BIGINT PRIMARY KEY,name VARCHAR(255),sku VARCHAR(80),barcode VARCHAR(80),stock_quantity INT NOT NULL,is_active BOOLEAN NOT NULL,updated_at DATETIME)");
        jdbc.execute("CREATE TABLE orders(id BIGINT PRIMARY KEY,order_number VARCHAR(100),payment_status VARCHAR(20),status VARCHAR(30),total_price DECIMAL(12,2),ordered_at DATETIME,updated_at DATETIME,status_actor VARCHAR(255),status_source VARCHAR(40),status_reason VARCHAR(500))");
        jdbc.execute("CREATE TABLE order_items(id BIGINT PRIMARY KEY,order_id BIGINT,product_id BIGINT,product_name VARCHAR(255),quantity INT)");
        jdbc.execute("CREATE TABLE delivery_jobs(id BIGINT PRIMARY KEY,order_id BIGINT UNIQUE,status VARCHAR(30))");
        jdbc.execute("CREATE TABLE payments(id BIGINT PRIMARY KEY,order_id BIGINT,user_tariff_id BIGINT,provider VARCHAR(20),provider_transaction_id VARCHAR(80),status VARCHAR(20),payme_create_time BIGINT,payme_perform_time BIGINT,payme_cancel_time BIGINT,payme_reason INT,updated_at DATETIME)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS supplier_invoices(receipt_id BIGINT PRIMARY KEY,invoice_amount DECIMAL(16,2))");
        jdbc.update("INSERT INTO products(id,name,stock_quantity,is_active) VALUES (1,'Baby food',10,1),(2,'Milk',0,1)");
        migrate();
        transactions=new DataSourceTransactionManager(ds);tx=new TransactionTemplate(transactions);
        WarehouseService target=new WarehouseService(jdbc);
        ReflectionTestUtils.setField(target,"enabled",true);target.verifySchema();service=proxy(target);
        target.allowUnregisteredSupplier=true;
    }
    void migrate() {
        new ResourceDatabasePopulator(new FileSystemResource("src/test/resources/live-schema-fixtures/warehouse-step1.sql")).execute(ds);
        for(String file:List.of("20261012_partial_returns.sql","20261017_receipt_approval.sql","20261017_location_hierarchy.sql","20261017_receipt_metadata.sql","20261031_receipt_shortage.sql"))new ResourceDatabasePopulator(new FileSystemResource("database/migrations/"+file)).execute(ds);
    }
    long post(long id) {
        var context=org.springframework.security.core.context.SecurityContextHolder.getContext();var previous=context.getAuthentication();
        context.setAuthentication(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("owner",null,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("SUPER_ADMIN"))));
        try{return service.postReceipt(id,Map.of("counts",jdbc.queryForList("SELECT product_id,quantity FROM warehouse_receipt_items WHERE receipt_id=?",id)));}finally{context.setAuthentication(previous);}
    }
    long qty(long id) { return jdbc.queryForObject("SELECT stock_quantity FROM products WHERE id=?",Long.class,id); }
    long count() { return jdbc.queryForObject("SELECT COUNT(*) FROM warehouse_stock_movements",Long.class); }
    long receipt(int quantity) {
        long location=service.createLocation(Map.of("code","A-03","name","Shelf","type","SHELF"));
        return service.createReceipt(Map.of("supplier_name","Supplier","items",List.of(Map.of("product_id",1,"quantity",quantity,"location_id",location,"unit_price","10","expiry_date",java.time.LocalDate.now().plusYears(1).toString()))));
    }
    @Test void movementDatesUseInclusiveTashkentDaysAndProductFilter() {
        jdbc.update("DELETE FROM warehouse_stock_movements");
        String sql="INSERT INTO warehouse_stock_movements(product_id,product_name,kind,quantity_change,stock_after,reference,actor,event_key,created_at) VALUES(?,'Food','OPENING',1,1,'test','SYSTEM',?,?)";
        jdbc.update(sql,1,"before","2026-10-16 18:59:59");
        jdbc.update(sql,1,"start","2026-10-16 19:00:00");
        jdbc.update(sql,1,"end","2026-10-17 18:59:59");
        jdbc.update(sql,1,"after","2026-10-17 19:00:00");
        jdbc.update(sql,2,"other","2026-10-17 12:00:00");
        assertEquals(2,((Number)service.movements(1L,1,20,"2026-10-17","2026-10-17").get("total")).intValue());
        assertEquals(3,((Number)service.movements(null,1,20,"2026-10-17","2026-10-17").get("total")).intValue());
        assertThrows(IllegalArgumentException.class,()->service.movements(null,1,20,"2026-10-18","2026-10-17"));
    }
    /** Kirim selling price: needed while the product has no price; becomes the product price on confirmation, kept in the price history. */
    @Test void unusedLocationIsDeletedUsedOneIsSwitchedOff() {
        for(String t:List.of("inventory_batches","inventory_documents","inventory_movements","inventory_bin_locks"))try{jdbc.execute("DELETE FROM "+t);}catch(Exception missing){}
        long unused=service.createLocation(Map.of("code","DEL-1","name","Shelf","type","SHELF"));
        assertEquals("DELETED",service.deleteLocation(unused));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM warehouse_locations WHERE id=?",Integer.class,unused));
        long used=service.createLocation(Map.of("code","DEL-2","name","Shelf","type","SHELF"));
        String expiry=java.time.LocalDate.now().plusYears(1).toString();
        long receipt=as("owner","SUPER_ADMIN",()->service.createReceipt(Map.of("supplier_name","S","items",List.of(Map.of("product_id",1,"quantity",1,"location_id",used,"unit_price","1000","expiry_date",expiry)))));
        assertEquals("DEACTIVATED",service.deleteLocation(used));
        assertEquals(0,jdbc.queryForObject("SELECT is_active FROM warehouse_locations WHERE id=?",Integer.class,used));
        assertEquals("WAREHOUSE_NOT_FOUND",assertThrows(WarehouseException.class,()->service.deleteLocation(999999)).getMessage());
        assertTrue(receipt>0);
    }
    @Test void receiptSalePriceSetsTheProductPriceOnConfirmation() {
        jdbc.execute("ALTER TABLE products ADD COLUMN price DECIMAL(12,2) NOT NULL DEFAULT 0");
        jdbc.execute("DROP TABLE IF EXISTS product_price_history");
        jdbc.execute("CREATE TABLE product_price_history(id BIGINT AUTO_INCREMENT PRIMARY KEY,product_id BIGINT,field_name VARCHAR(40),old_amount DECIMAL(12,2),new_amount DECIMAL(12,2),reason VARCHAR(500),changed_by VARCHAR(255),changed_at DATETIME)");
        new ResourceDatabasePopulator(new FileSystemResource("database/migrations/20261209_receipt_sale_price.sql")).execute(ds);
        new ResourceDatabasePopulator(new FileSystemResource("database/migrations/20261209_receipt_sale_price.sql")).execute(ds);
        jdbc.update("UPDATE products SET price=0 WHERE id=2");jdbc.update("UPDATE products SET price=5000 WHERE id=1");
        long location=service.createLocation(Map.of("code","A-09","name","Shelf","type","SHELF"));
        String expiry=java.time.LocalDate.now().plusYears(1).toString();
        java.util.function.Function<Map<String,Object>,Map<String,Object>> line=extra->{var m=new HashMap<String,Object>(Map.of("product_id",2,"quantity",4,"location_id",location,"unit_price","3000","expiry_date",expiry));m.putAll(extra);return m;};
        // Product 2 has no price yet: the Kirim must give one.
        assertEquals("RECEIPT_SALE_PRICE_REQUIRED",assertThrows(WarehouseException.class,()->as("owner","SUPER_ADMIN",()->service.createReceipt(Map.of("supplier_name","S","items",List.of(line.apply(Map.of()))))) ).getMessage());
        assertEquals("WAREHOUSE_INVALID_INPUT",assertThrows(WarehouseException.class,()->as("owner","SUPER_ADMIN",()->service.createReceipt(Map.of("supplier_name","S","items",List.of(line.apply(Map.of("sale_price","-1"))))))).getMessage());
        long id=as("owner","SUPER_ADMIN",()->service.createReceipt(Map.of("supplier_name","S","items",List.of(line.apply(Map.of("sale_price","4500")),
                Map.of("product_id",1,"quantity",1,"location_id",location,"unit_price","10","expiry_date",expiry)))));
        assertEquals(0,jdbc.queryForObject("SELECT price FROM products WHERE id=2",java.math.BigDecimal.class).signum(),"a draft changes no price");
        assertEquals(new java.math.BigDecimal("4500.00"),((List<Map<String,Object>>)service.receipt(id).get("items")).stream().filter(i->((Number)i.get("product_id")).longValue()==2).findFirst().get().get("sale_price"));
        post(id);
        assertEquals(new java.math.BigDecimal("4500.00"),jdbc.queryForObject("SELECT price FROM products WHERE id=2",java.math.BigDecimal.class));
        assertEquals(new java.math.BigDecimal("5000.00"),jdbc.queryForObject("SELECT price FROM products WHERE id=1",java.math.BigDecimal.class),"no selling price = price kept");
        assertEquals("Kirim KR-"+id,jdbc.queryForObject("SELECT reason FROM product_price_history WHERE product_id=2",String.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM product_price_history",Integer.class));
        // A staff member without the price permission can't change a price through Kirim.
        assertEquals("ADMIN_PERMISSION_DENIED",assertThrows(WarehouseException.class,()->as("worker","PERM:warehouse.edit",()->service.createReceipt(Map.of("supplier_name","S","items",List.of(line.apply(Map.of("sale_price","4600"))))))).getMessage());
    }
    /** Q-19 (TZ v14): during the trial the operator confirms his own receipt; with the switch on a second person must. */
    @Test void ownReceiptConfirmationFollowsTheQ19Switch() {
        conditionMigration();
        long location=service.createLocation(Map.of("code","A-19","name","Shelf","type","SHELF"));
        java.util.function.Supplier<Long> create=()->as("operator","ADMIN",()->service.createReceipt(Map.of("supplier_name","S","items",List.of(Map.of("product_id",1,"quantity",2,"location_id",location,"unit_price","10","expiry_date",java.time.LocalDate.now().plusYears(1).toString())))));
        java.util.function.Function<Long,Long> confirm=id->as("operator","ADMIN",()->service.postReceipt(id,Map.of("counts",jdbc.queryForList("SELECT product_id,quantity FROM warehouse_receipt_items WHERE receipt_id=?",id))));
        long first=create.get();
        assertEquals(first,confirm.apply(first),"switch off (default): the operator confirms his own receipt");
        assertEquals(12,qty(1));
        jdbc.update("INSERT INTO strict_rules(code,staff_enabled,owner_enabled,updated_by,updated_at) VALUES('Q-19',1,0,'owner',UTC_TIMESTAMP())");
        long second=create.get();
        assertEquals("WAREHOUSE_SEPARATE_APPROVER_REQUIRED",assertThrows(WarehouseException.class,()->confirm.apply(second)).getMessage());
        assertEquals(second,(long)as("checker","ADMIN",()->service.postReceipt(second,Map.of("counts",jdbc.queryForList("SELECT product_id,quantity FROM warehouse_receipt_items WHERE receipt_id=?",second)))));
        assertEquals(14,qty(1));
    }
    @Test void draftDoesNotChangeStockAndConfirmationIsIdempotent() {
        long id=receipt(5);assertEquals(10,qty(1));assertEquals(2,count());
        post(id);post(id);
        assertEquals(15,qty(1));assertEquals(3,count());
        assertEquals("POSTED",service.receipt(id).get("status"));
    }
    static final String PNG="iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";
    void conditionMigration(){
        jdbc.execute("DROP TABLE IF EXISTS strict_rules_audit");jdbc.execute("DROP TABLE IF EXISTS strict_rules");
        for(String file:List.of("20261021_strict_rules.sql","20261022_strict_rules_value.sql","20261022_receipt_condition.sql","20261022_receipt_condition.sql"))new ResourceDatabasePopulator(new FileSystemResource("database/migrations/"+file)).execute(ds);
        new com.ninimum.api.admin.access.StrictRules(jdbc);
    }
    <T> T as(String name,String role,java.util.function.Supplier<T> action){
        var context=org.springframework.security.core.context.SecurityContextHolder.getContext();var previous=context.getAuthentication();
        context.setAuthentication(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(name,null,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority(role))));
        try{return action.get();}finally{context.setAuthentication(previous);}
    }
    @Test void unfitGoodsNeedAPhotoAreRecordedAndNeverBecomeStock() {
        conditionMigration();long id=receipt(5);
        var unfit=new HashMap<String,Object>(Map.of("product_id",1,"quantity",3,"unfit_quantity",2,"unfit_condition","DAMAGED"));
        assertEquals("RECEIPT_PHOTO_REQUIRED",assertThrows(WarehouseException.class,()->as("checker","ADMIN",()->service.postReceipt(id,Map.of("counts",List.of(unfit))))).getMessage());
        var short1=new HashMap<String,Object>(Map.of("product_id",1,"quantity",3,"unfit_quantity",1,"unfit_condition","DAMAGED","unfit_photo_base64",PNG));
        assertEquals("WAREHOUSE_COUNT_MISMATCH",assertThrows(WarehouseException.class,()->as("checker","ADMIN",()->service.postReceipt(id,Map.of("counts",List.of(short1))))).getMessage());
        unfit.put("unfit_photo_base64",PNG);
        as("checker","ADMIN",()->service.postReceipt(id,Map.of("counts",List.of(unfit))));
        assertEquals(13,qty(1),"only the 3 fit pieces become stock");
        @SuppressWarnings("unchecked") var item=((List<Map<String,Object>>)service.receipt(id).get("items")).get(0);
        assertEquals(3,((Number)item.get("fit_quantity")).intValue());assertEquals(2,((Number)item.get("unfit_quantity")).intValue());
        assertEquals("DAMAGED",item.get("unfit_condition"));assertTrue(String.valueOf(item.get("unfit_photo_data")).startsWith("data:image/"));
        service.reverseReceipt(id,"Wrong supplier");
        assertEquals(10,qty(1),"reversal takes back only what went into stock");
    }
    @Test void aPurchasePriceFarFromThePreviousOneNeedsANote() {
        conditionMigration();post(receipt(5));
        long location=((Number)jdbc.queryForObject("SELECT id FROM warehouse_locations WHERE code='A-03'",Long.class)).longValue();
        java.util.function.Function<Map<String,Object>,Map<String,Object>> line=extra->{var m=new HashMap<String,Object>(Map.of("product_id",1,"quantity",1,"location_id",location,"expiry_date",java.time.LocalDate.now().plusYears(1).toString()));m.putAll(extra);return m;};
        assertEquals("RECEIPT_PRICE_NOTE_REQUIRED",assertThrows(WarehouseException.class,()->service.createReceipt(Map.of("supplier_name","S","items",List.of(line.apply(Map.of("unit_price","13")))))).getMessage());
        long noted=service.createReceipt(Map.of("supplier_name","S","items",List.of(line.apply(Map.of("unit_price","13","price_note","New supplier price list")))));
        assertEquals("New supplier price list",jdbc.queryForObject("SELECT price_note FROM warehouse_receipt_items WHERE receipt_id=?",String.class,noted));
        service.createReceipt(Map.of("supplier_name","S","items",List.of(line.apply(Map.of("unit_price","11")))));
        var costs=service.previousCosts(List.of(1L,2L));
        assertEquals(20,costs.get("threshold_percent"));assertEquals(0,new java.math.BigDecimal("10").compareTo((java.math.BigDecimal)((Map<?,?>)costs.get("costs")).get("1")));
        assertFalse(((Map<?,?>)costs.get("costs")).containsKey("2"));
        assertEquals(false,as("owner","SUPER_ADMIN",()->service.previousCosts(List.of(1L)).get("note_required")),"Q-4 is off for the owner by default");
    }
    // TZ v13 item 3: a receipt needs a supplier from the list.
    @Test void receiptWithoutRegisteredSupplierIsRefused() {
        WarehouseService strict=new WarehouseService(jdbc);ReflectionTestUtils.setField(strict,"enabled",true);
        assertEquals("WAREHOUSE_SUPPLIER_REQUIRED",assertThrows(WarehouseException.class,()->strict.createReceipt(Map.of("supplier_name","Typed name","items",List.of()))).getMessage());
    }
    @Test void reversalPreservesOriginalAndCannotRepeat() {
        long id=receipt(5);post(id);service.reverseReceipt(id,"Wrong invoice");service.reverseReceipt(id,"Retry");
        assertEquals(10,qty(1));assertEquals(4,count());
        assertEquals("REVERSED",service.receipt(id).get("status"));
        assertEquals("Wrong invoice",service.receipt(id).get("reversal_reason"));
    }
    @Test void reversalCannotCreateNegativeStock() {
        long id=receipt(12);post(id);
        tx.execute(status -> {jdbc.update("UPDATE products SET stock_quantity=1 WHERE id=1");service.recordChange(1,-21,"SALE","ORDER-1","SYSTEM","","test-sale");return null;});
        long history=count();
        assertEquals("WAREHOUSE_INSUFFICIENT_STOCK",assertThrows(WarehouseException.class,()->service.reverseReceipt(id,"Mistake")).getMessage());
        assertEquals(1,qty(1));assertEquals(history,count());assertEquals("POSTED",service.receipt(id).get("status"));
    }
    @Test void failureOnSecondLineRollsBackFirstLineAndHistory() {
        long location=service.createLocation(Map.of("code","A","name","Shelf","type","SHELF"));
        long id=service.createReceipt(Map.of("supplier_name","Supplier","items",List.of(
                Map.of("product_id",1,"quantity",3,"location_id",location,"unit_price","10","expiry_date",java.time.LocalDate.now().plusYears(1).toString()),Map.of("product_id",2,"quantity",4,"location_id",location,"unit_price","10","expiry_date",java.time.LocalDate.now().plusYears(1).toString()))));
        jdbc.update("UPDATE products SET stock_quantity=2147483647 WHERE id=2");
        assertThrows(WarehouseException.class,()->post(id));
        assertEquals(10,qty(1));assertEquals(2147483647,qty(2));assertEquals(2,count());assertEquals("DRAFT",service.receipt(id).get("status"));
    }
    // TZ v12 B4: goods of an inactive product can be received; the product stays off sale.
    @Test void inactiveProductCanBeReceived() {
        jdbc.update("UPDATE products SET is_active=0 WHERE id=1");
        long id=receipt(5);post(id);
        assertEquals(15,qty(1));assertEquals(0,jdbc.queryForObject("SELECT is_active FROM products WHERE id=1",Integer.class));
    }
    @Test void migrationCanRunAgainWithoutChangingBalances() {
        long id=receipt(5);post(id);migrate();
        assertEquals(15,qty(1));assertEquals(3,count());
    }
    @Test void simultaneousConfirmationsAddStockOnlyOnce() throws Exception {
        long id=receipt(5);ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->post(id));var b=pool.submit(()->post(id));
            a.get(10,TimeUnit.SECONDS);b.get(10,TimeUnit.SECONDS);
            assertEquals(15,qty(1));assertEquals(3,count());
        } finally {pool.shutdownNow();}
    }
    @Test void invalidQuantityDuplicateProductAndEmptyReversalAreRejected() {
        assertThrows(WarehouseException.class,()->WarehouseService.positive(1.5));
        assertThrows(WarehouseException.class,()->WarehouseService.positive(-1));
        assertThrows(WarehouseException.class,()->service.reverseReceipt(receipt(1)," "));
        assertThrows(WarehouseException.class,()->service.requireDocumentStock(Map.of("stock_quantity",20)));
    }
    @Test void paidQueueExcludesUnpaidCancelledAndAcceptedOrders() {
        for(int i=1;i<=4;i++) jdbc.update("INSERT INTO orders(id,order_number,payment_status,status,total_price,ordered_at,updated_at) VALUES (?,? ,? ,?,100,NOW(),NOW())",i,"ORDER-"+i,i==2?"PENDING":"PAID",i==3?"CANCELLED":"CONFIRMED");
        jdbc.update("INSERT INTO delivery_jobs VALUES (1,4,'ACCEPTED')");
        var result=service.preparation(1,20);
        assertEquals(1L,result.get("total"));
        assertEquals(1L,((Number)((Map<?,?>)((List<?>)result.get("items")).get(0)).get("id")).longValue());
    }
    IPaymeService payments() throws Exception {
        SqlSessionFactoryBean factory=new SqlSessionFactoryBean();factory.setDataSource(ds);
        var config=new org.apache.ibatis.session.Configuration();config.getTypeAliasRegistry().registerAlias("camelMap",CamelCaseMap.class);
        factory.setConfiguration(config);factory.setMapperLocations(new FileSystemResource("src/main/resources/mapper/Payme/PaymeMapper.xml"));
        PaymeMapper mapper=new SqlSessionTemplate(Objects.requireNonNull(factory.getObject())).getMapper(PaymeMapper.class);
        PaymeService target=new PaymeService(new ObjectMapper(),mapper,service);return proxy(target);
    }
    PaymeRequest request(String method) {
        PaymeRequest request=new PaymeRequest();request.setMethod(method);request.setId(1);
        request.setParams(new ObjectMapper().valueToTree(Map.of("id","txn-1")));return request;
    }
    void orderPayment() {
        jdbc.update("INSERT INTO orders(id,order_number,payment_status,status,total_price,ordered_at,updated_at) VALUES (1,'ORDER-1','PENDING','PENDING',100,NOW(),NOW())");
        jdbc.update("INSERT INTO order_items VALUES (1,1,1,'Baby food',2)");
        jdbc.update("INSERT INTO payments(id,order_id,provider,provider_transaction_id,status,payme_create_time) VALUES (1,1,'PAYME','txn-1','CREATED',1)");
    }
    @Test void paymeSaleAndRefundRetriesChangeStockOnlyOnce() throws Exception {
        orderPayment();IPaymeService payments=payments();
        assertNull(payments.handleRequest(request("PerformTransaction")).getError());
        assertNull(payments.handleRequest(request("PerformTransaction")).getError());
        assertEquals(8,qty(1));assertEquals(3,count());
        assertNull(payments.handleRequest(request("CancelTransaction")).getError());
        assertNull(payments.handleRequest(request("CancelTransaction")).getError());
        assertEquals(10,qty(1));assertEquals(4,count());
    }
    @Test void simultaneousPaymeCallbacksCannotDeductTwice() throws Exception {
        orderPayment();IPaymeService payments=payments();ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->payments.handleRequest(request("PerformTransaction")));
            var b=pool.submit(()->payments.handleRequest(request("PerformTransaction")));
            assertNull(a.get(10,TimeUnit.SECONDS).getError());assertNull(b.get(10,TimeUnit.SECONDS).getError());
            assertEquals(8,qty(1));assertEquals(3,count());
        } finally {pool.shutdownNow();}
    }
    @Test void insufficientSecondProductRollsBackWholePaymentAndLedger() throws Exception {
        orderPayment();jdbc.update("INSERT INTO order_items VALUES (2,1,2,'Milk',1)");
        assertNotNull(payments().handleRequest(request("PerformTransaction")).getError());
        assertEquals(10,qty(1));assertEquals(0,qty(2));assertEquals(2,count());
        assertEquals("CREATED",jdbc.queryForObject("SELECT status FROM payments WHERE id=1",String.class));
    }
    // Q-16 period closing: closes the books until a date on this test DB; returns a cleanup that reopens everything.
    Runnable closeUntil(String day){
        jdbc.execute("DROP TABLE IF EXISTS period_closings");
        for(String f:List.of("20261021_strict_rules.sql","20261022_period_close.sql"))new ResourceDatabasePopulator(new FileSystemResource("database/migrations/"+f)).execute(jdbc.getDataSource());
        new com.ninimum.api.finance.PeriodClose(jdbc);
        jdbc.update("INSERT INTO period_closings(closed_until,changed_by,changed_at) VALUES(?,'test',UTC_TIMESTAMP())",day);
        return()->jdbc.update("DELETE FROM period_closings");
    }
    @Test void closedPeriodBlocksReceiptsAndTheirReversal() {
        long id=receipt(5);post(id);
        Runnable reopen=closeUntil(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Tashkent")).toString());
        try{
            assertEquals("PERIOD_CLOSED",assertThrows(WarehouseException.class,()->service.reverseReceipt(id,"Wrong invoice")).getMessage());
            assertEquals("PERIOD_CLOSED",assertThrows(WarehouseException.class,()->service.createReceipt(Map.of("supplier_name","Supplier"))).getMessage());
            assertEquals(15,qty(1));assertEquals("POSTED",service.receipt(id).get("status"));
        }finally{reopen.run();}
        service.reverseReceipt(id,"Wrong invoice");assertEquals(10,qty(1));
    }
}
