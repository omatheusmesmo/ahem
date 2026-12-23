package dev.omatheusmesmo.ahem.application.tenancy;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.interceptor.InterceptorBinding;

/**
 * Runs the method with the rows of every user visible, see {@link OwnerScope}. It is for work that exists to
 * cross users or that has no user yet. Never put it on a method that answers a request with what it reads for a
 * user other than the one asking.
 */
@InterceptorBinding
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.METHOD, ElementType.TYPE })
public @interface AcrossOwners {
}
