package dev.w22ndc.demo.api;

import dev.w22ndc.demo.dto.*;
import java.io.IOException;
import java.util.Optional;

public interface OrderGateway {
    long send(String unitId, Order action) throws IOException, InterruptedException;
    long workshop(Order.Assemble action) throws IOException, InterruptedException;
    Optional<OrderResult> result(long id) throws IOException, InterruptedException;
    /** Remove this receipt only. Passive transports may leave navigation to the caller. */
    default boolean remove(String unitId,long receipt) throws IOException,InterruptedException { return false; }
    default long project(Order.Project action) throws IOException,InterruptedException {
        throw new UnsupportedOperationException("FFA workshop unavailable on this transport");
    }
    default void cancelWorkshop(long id) throws IOException,InterruptedException {
        throw new UnsupportedOperationException("Workshop cancellation unavailable on this transport");
    }
}
