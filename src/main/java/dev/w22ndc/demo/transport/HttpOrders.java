package dev.w22ndc.demo.transport;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.w22ndc.demo.W22ndcClient;
import dev.w22ndc.demo.api.OrderGateway;
import dev.w22ndc.demo.dto.*;
import java.io.IOException;
import java.util.Optional;

public final class HttpOrders implements OrderGateway {
    private static final ObjectMapper JSON = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);
    private final W22ndcClient api;
    private final W22ndcClient.Room room;
    public HttpOrders(W22ndcClient api, W22ndcClient.Room room) { this.api = api; this.room = room; }
    private ObjectNode encode(Order order) {
        ObjectNode body = JSON.valueToTree(order);
        return body.put("type",order.type());
    }
    public long send(String unitId, Order order) throws IOException, InterruptedException {
        return api.sendOrder(room,unitId,encode(order));
    }
    public long workshop(Order.Assemble order) throws IOException, InterruptedException {
        return api.workshopAction(room,encode(order));
    }
    public Optional<OrderResult> result(long id) throws IOException, InterruptedException {
        try {
            var value = api.orderResult(room,id);
            if (value.required("orderId").asLong()!=id) throw new IOException("Mismatched order receipt");
            return Optional.of(new OrderResult(id,value.required("outcome").asText(),value.required("tick").asLong(),
                value.hasNonNull("pileId") ? value.get("pileId").asLong() : null));
        } catch (W22ndcClient.ApiError e) {
            if (e.status()!=404) throw e;
            return Optional.empty();
        }
    }
    @Override public boolean remove(String unitId,long receipt) throws IOException,InterruptedException {
        try {
            api.removeOrder(room,unitId,receipt);
            return true;
        } catch (W22ndcClient.ApiError e) {
            // Completion can win the race with a request to stop an approach.
            if (result(receipt).isPresent()) return false;
            throw e;
        }
    }
    @Override public long project(Order.Project order) throws IOException,InterruptedException {
        return api.workshopAction(room,encode(order));
    }
    @Override public void cancelWorkshop(long id) throws IOException,InterruptedException { api.cancelWorkshop(room,id); }
}
