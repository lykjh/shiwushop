package com.shiwushop.support;

import org.flywaydb.core.Flyway;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

public final class LegacyTradeFixture {
    private LegacyTradeFixture() {
    }

    public static Flyway flyway(String url, String user, String password, String version) {
        return Flyway.configure().dataSource(url, user, password)
                .locations("classpath:db/migration").target(version).load();
    }

    public static void prepareV39(String url, String user, String password) throws Exception {
        flyway(url, user, password, "39").migrate();
        try (Connection db = DriverManager.getConnection(url, user, password);
             Statement sql = db.createStatement()) {
            sql.execute("INSERT INTO users(id,nickname) VALUES (9101,'legacy buyer'),(9102,'legacy shop owner')");
            sql.execute("INSERT INTO categories(id,level,name) VALUES (9201,1,'legacy category')");
            sql.execute("INSERT INTO shops(id,owner_user_id,name) VALUES (9202,9102,'legacy shop')");
            sql.execute("INSERT INTO products(id,shop_id,category_id,name,status) VALUES "
                    + "(9203,9202,9201,'legacy product','OFF_SALE')");
            sql.execute("INSERT INTO skus(id,product_id,option_signature,price,stock) VALUES "
                    + "(9204,9203,REPEAT('a',64),10.00,0)");
            sql.execute("INSERT INTO orders(id,user_id,shop_id,total_amount,status,pay_expires_at,paid_at,"
                    + "consignee_ciphertext,phone_ciphertext,province,city,district,detail_ciphertext,shipping_key_version) VALUES "
                    + "(9301,9101,9202,30.00,'PAID','2026-01-02','2026-01-01',X'01',X'01','P','C','D',X'01',1),"
                    + "(9302,9101,9202,20.00,'PAID','2026-01-02','2026-01-01',X'01',X'01','P','C','D',X'01',1),"
                    + "(9303,9101,9202,20.00,'PAID','2026-01-02','2026-01-01',X'01',X'01','P','C','D',X'01',1)");
            sql.execute("INSERT INTO order_items(id,order_id,sku_id,product_name,sku_spec,quantity,unit_price) VALUES "
                    + "(9401,9301,9204,'legacy product','base',3,10.00),"
                    + "(9402,9302,9204,'legacy product','base',2,10.00),"
                    + "(9403,9303,9204,'legacy product','base',2,10.00)");
            sql.execute("INSERT INTO shipments(id,order_id,carrier_name,tracking_no,status,shipped_by_user_id,"
                    + "shipped_at,auto_confirm_at,confirmed_at,confirm_source) VALUES "
                    + "(9501,9301,'legacy','one','CONFIRMED',9102,'2026-01-03','2026-01-13','2026-01-04','BUYER'),"
                    + "(9502,9302,'legacy','two','SHIPPED',9102,'2026-01-03','2026-01-13',NULL,NULL),"
                    + "(9503,9303,'legacy','three','CONFIRMED',9102,'2026-01-03','2026-01-13','2026-01-04','BUYER')");
            sql.execute("INSERT INTO after_sale_cases(id,order_id,type,status,reason,refund_amount,requested_at,finished_at) VALUES "
                    + "(9601,9301,'REFUND_ONLY','REFUNDED','before ship',10.00,'2026-01-01','2026-01-02'),"
                    + "(9602,9302,'REFUND_ONLY','REFUNDED','after ship',10.00,'2026-01-04','2026-01-05'),"
                    + "(9603,9303,'REFUND_ONLY','REFUNDED','same second',10.00,'2026-01-02','2026-01-03')");
            sql.execute("INSERT INTO after_sale_items(id,case_id,order_item_id,quantity,refund_amount) VALUES "
                    + "(9701,9601,9401,1,10.00),(9702,9602,9402,1,10.00),(9703,9603,9403,1,10.00)");
        }
    }
}
