package com.trading.market_service.feed;

import com.trading.market_service.instrument.InstrumentQueries;
import com.trading.market_service.instrument.InstrumentRef;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SubscriptionManagerTest {

    private static final InstrumentRef A = new InstrumentRef(1, "A", "INE000000001");
    private static final InstrumentRef B = new InstrumentRef(2, "B", "INE000000002");
    private static final InstrumentRef C = new InstrumentRef(3, "C", "INE000000003");

    private final MarketDataAdapter adapter = mock(MarketDataAdapter.class);
    private final InstrumentQueries instruments = mock(InstrumentQueries.class);

    @Test
    void viewedStocksStaySubscribedUntilTheLastViewerLeaves() {
        when(adapter.isConfigured()).thenReturn(true);
        SubscriptionManager manager = new SubscriptionManager(adapter, instruments, false, 10);

        manager.view(A);
        manager.view(A);
        manager.release(A);
        assertThat(manager.instrumentFor(A.upstoxKey())).isEqualTo(A);

        manager.release(A);
        assertThat(manager.instrumentFor(A.upstoxKey())).isNull();
        verify(adapter).subscribe(Set.of(A.upstoxKey()));
        verify(adapter).unsubscribe(Set.of(A.upstoxKey()));
    }

    @Test
    void aViewedStockWinsOverTheIndexWhenTheLimitIsReached() {
        when(adapter.isConfigured()).thenReturn(true);
        when(instruments.nifty500Refs()).thenReturn(List.of(A, B));
        SubscriptionManager manager = new SubscriptionManager(adapter, instruments, true, 2);
        manager.refreshUniverse();

        manager.view(C);

        assertThat(manager.subscribedCount()).isEqualTo(2);
        assertThat(manager.instrumentFor(C.upstoxKey())).isEqualTo(C);
        assertThat(manager.instrumentFor(B.upstoxKey())).isNull();
    }
}
