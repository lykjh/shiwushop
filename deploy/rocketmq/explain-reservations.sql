-- Outbox 已移除；仅在隔离库核对包裹到期扫描索引，不创建样本。
EXPLAIN ANALYZE
SELECT shipment.id FROM shipments shipment
        JOIN orders order_head ON order_head.id = shipment.order_id
        WHERE shipment.status = 'SHIPPED' AND shipment.carrier_signed_at IS NOT NULL
        AND shipment.auto_confirm_at <= NOW()
        AND shipment.allocation_state='COMPLETE' AND order_head.fulfillment_state='READY'
        AND (SELECT COALESCE(SUM(si.quantity),0) FROM shipment_items si
             WHERE si.shipment_id=shipment.id) >
            (SELECT COALESCE(SUM(ai.quantity),0) FROM after_sale_items ai
             JOIN after_sale_cases sale ON sale.id=ai.case_id AND sale.status='REFUNDED'
             WHERE ai.source_shipment_id=shipment.id)
        ORDER BY shipment.auto_confirm_at, shipment.id LIMIT 50;
