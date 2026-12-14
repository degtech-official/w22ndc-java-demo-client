package dev.w22ndc.demo.actions;

import dev.w22ndc.demo.api.OrderGateway;
import dev.w22ndc.demo.dto.Order;
import dev.w22ndc.demo.dto.OrderResult;
import java.io.IOException;
import java.time.Duration;
import java.util.List;

/** Base workshop actions use their own endpoint and share the public order receipt mechanism. */
public final class WorkshopActions {
    private final OrderGateway orders;
    private final OrderTracker receipts;
    public WorkshopActions(OrderGateway orders, OrderTracker receipts) {
        this.orders = orders;
        this.receipts = receipts;
    }
    public OrderResult assemble(List<String> partIds) throws IOException, InterruptedException {
        return receipts.await(orders.workshop(new Order.Assemble(partIds)),Duration.ofSeconds(90));
    }
    /** Returns the server receipt immediately. Use status or await when a line is blocked. */
    public long submit(List<String> parts) throws IOException,InterruptedException {
        return orders.workshop(new Order.Assemble(parts));
    }
    public long extend(List<String> ids) throws IOException,InterruptedException {
        return orders.project(new Order.Project("EXTEND",ids));
    }
    public long installRecycler(List<String> ids) throws IOException,InterruptedException {
        return orders.project(new Order.Project("INSTALL_RECYCLER",ids));
    }
    public long recycle(String id) throws IOException,InterruptedException {
        return orders.project(new Order.Project("RECYCLE",List.of(id)));
    }
    public long fabricate(String kind) throws IOException,InterruptedException {
        return orders.project(new Order.Project("FABRICATE",List.of(kind)));
    }
    public void cancel(long receipt) throws IOException,InterruptedException {orders.cancelWorkshop(receipt);}
    public java.util.Optional<OrderResult> status(long receipt) throws IOException,InterruptedException {
        return orders.result(receipt);
    }
    public OrderResult await(long receipt, Duration timeout) throws IOException,InterruptedException {
        return receipts.await(receipt,timeout);
    }
}
