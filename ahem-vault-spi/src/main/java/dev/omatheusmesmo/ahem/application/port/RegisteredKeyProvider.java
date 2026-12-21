package dev.omatheusmesmo.ahem.application.port;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import jakarta.inject.Qualifier;

/**
 * Qualifies concrete {@link KeyProvider} implementations so the registry can discover every
 * installed provider while producing the single active unqualified {@link KeyProvider} bean.
 */
@Qualifier
@Documented
@Retention(RetentionPolicy.RUNTIME)
public @interface RegisteredKeyProvider {
}
