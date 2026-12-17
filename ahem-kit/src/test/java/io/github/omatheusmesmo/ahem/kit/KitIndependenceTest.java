package io.github.omatheusmesmo.ahem.kit;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class KitIndependenceTest {

    @Test
    void kitClasspathHasNoQuarkusRuntime() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("io.quarkus.runtime.Quarkus"));
    }
}
