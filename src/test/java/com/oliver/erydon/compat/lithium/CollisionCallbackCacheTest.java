package com.oliver.erydon.compat.lithium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class CollisionCallbackCacheTest {
    private static final String METHOD = "onEntityCollision";

    @Test
    void repeatedNegativeUsesTheConcreteClassAndParameterTypes() {
        class Base {}
        class Child extends Base {}
        Class<?>[] parameters = {String.class, long.class};
        AtomicInteger calls = new AtomicInteger();
        Operation<Boolean> original = args -> {
            calls.incrementAndGet();
            return args[0] == Child.class;
        };

        assertFalse(lookup(Base.class, parameters, original));
        assertFalse(lookup(Base.class, parameters.clone(), original));
        assertTrue(lookup(Child.class, parameters, original));
        assertEquals(2, calls.get());
    }

    @Test
    void positiveAnswersAreRetriedIncludingAnOptionalClassFallback() {
        class Fixture {}
        Class<?>[] parameters = {};
        AtomicInteger calls = new AtomicInteger();
        // Lithium can return true until a missing parameter class can be resolved.
        Operation<Boolean> original = args -> calls.incrementAndGet() <= 2;

        assertTrue(lookup(Fixture.class, parameters, original));
        assertTrue(lookup(Fixture.class, parameters, original));
        assertFalse(lookup(Fixture.class, parameters, original));
        assertFalse(lookup(Fixture.class, parameters, original));
        assertEquals(3, calls.get());
    }

    @Test
    void unexpectedFailuresPropagateAndLeaveTheNextLookupUntouched() {
        class Fixture {}
        Class<?>[] parameters = {int.class};
        LinkageError failure = new LinkageError("unresolved dependency");
        assertSame(failure, assertThrows(LinkageError.class,
                () -> lookup(Fixture.class, parameters, args -> { throw failure; })));
        assertTrue(lookup(Fixture.class, parameters, args -> true));
    }

    @Test
    void aSavedNegativeDoesNotCoverADifferentReflectionQuery() {
        class Fixture {}
        Class<?>[] parameters = {String.class, long.class};
        assertFalse(lookup(Fixture.class, parameters, args -> false));

        assertDelegates(Fixture.class, Number.class, true, METHOD, parameters);
        assertDelegates(Fixture.class, Object.class, true, "differentMethod", parameters);
        assertDelegates(Fixture.class, Object.class, false, METHOD, parameters);
        assertDelegates(Fixture.class, Object.class, true, METHOD, new Class<?>[]{long.class, String.class});

        parameters[0] = Integer.class;
        assertDelegates(Fixture.class, Object.class, true, METHOD, parameters);
        assertFalse(lookup(Fixture.class, new Class<?>[]{String.class, long.class},
                args -> fail("The original signature already has a known negative")));
    }

    @Test
    void falseFallbackNeverInstallsANegative() {
        class Fixture {}
        Class<?>[] parameters = {long.class};
        assertFalse(CollisionCallbackCache.lookup(Fixture.class, Object.class, false, METHOD, parameters, args -> false));
        assertDelegates(Fixture.class, Object.class, false, METHOD, parameters);
    }

    private static boolean lookup(Class<?> type, Class<?>[] parameters, Operation<Boolean> original) {
        return CollisionCallbackCache.lookup(type, Object.class, true, METHOD, parameters, original);
    }

    private static void assertDelegates(Class<?> type, Class<?> stop, boolean fallback,
                                        String method, Class<?>[] parameters) {
        AtomicInteger calls = new AtomicInteger();
        assertTrue(CollisionCallbackCache.lookup(type, stop, fallback, method, parameters, args -> {
            calls.incrementAndGet();
            assertEquals(5, args.length);
            assertSame(type, args[0]);
            assertSame(stop, args[1]);
            assertEquals(fallback, args[2]);
            assertEquals(method, args[3]);
            assertSame(parameters, args[4]);
            return true;
        }));
        assertEquals(1, calls.get());
    }
}
