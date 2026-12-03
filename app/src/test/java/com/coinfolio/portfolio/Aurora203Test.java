package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class Aurora203Test {
    @Test public void freshCacheAndDisabledAutomationSuppressNetwork() {
        long now=8000000, fresh=now-120000;
        assertFalse(QuoteRefreshPolicy.shouldFetch(false,true,true,now,fresh,5,Long.MAX_VALUE));
        assertTrue(QuoteRefreshPolicy.shouldFetch(false,true,false,now,fresh,5,Long.MAX_VALUE));
        assertTrue(QuoteRefreshPolicy.shouldFetch(false,true,true,now,now-300000,5,Long.MAX_VALUE));
        assertFalse(QuoteRefreshPolicy.shouldFetch(false,false,false,now,0,5,Long.MAX_VALUE));
        assertTrue(QuoteRefreshPolicy.shouldFetch(true,false,true,now,fresh,60,0));
        assertFalse(QuoteRefreshPolicy.shouldFetch(false,true,false,now,0,15,61000));
        assertEquals(0,QuoteRefreshPolicy.remaining(now,now+1,5));
        assertEquals(5,QuoteRefreshPolicy.minutes(23));
    }
}
