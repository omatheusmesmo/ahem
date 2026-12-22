package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.metadata.BeanDescriptor;
import jakarta.validation.metadata.ConstraintDescriptor;
import jakarta.validation.metadata.ContainerElementTypeDescriptor;
import jakarta.validation.metadata.PropertyDescriptor;

import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.api.ApiKeyCreateRequest;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import dev.omatheusmesmo.ahem.api.BulkApproveRequest;
import dev.omatheusmesmo.ahem.api.InvitationCreateRequest;
import dev.omatheusmesmo.ahem.api.KitAccountRequest;
import dev.omatheusmesmo.ahem.api.KitDescriptorRequest;
import dev.omatheusmesmo.ahem.api.KitImportPathRequest;
import dev.omatheusmesmo.ahem.api.KitImportRequest;
import dev.omatheusmesmo.ahem.api.KitItemRequest;
import dev.omatheusmesmo.ahem.api.KitMediaRequest;
import dev.omatheusmesmo.ahem.api.KitPostRequest;
import dev.omatheusmesmo.ahem.api.KitPublicationRequest;
import dev.omatheusmesmo.ahem.api.KitSeriesRequest;
import dev.omatheusmesmo.ahem.api.ManualMetricsRequest;
import dev.omatheusmesmo.ahem.api.PasswordChangeRequest;
import dev.omatheusmesmo.ahem.api.PostCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemRequest;
import dev.omatheusmesmo.ahem.api.PublicationMediaRequest;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import dev.omatheusmesmo.ahem.api.PublicationUpdateRequest;
import dev.omatheusmesmo.ahem.api.RoleCeilingRequest;
import dev.omatheusmesmo.ahem.api.SeriesCreateRequest;

class RequestValidationMessagesTest {

    private static final List<Class<?>> REQUESTS = List.of(ApiKeyCreateRequest.class,
            ApplyDefaultSlotsRequest.class, BulkApproveRequest.class, InvitationCreateRequest.class,
            KitAccountRequest.class, KitDescriptorRequest.class, KitImportPathRequest.class, KitImportRequest.class,
            KitItemRequest.class, KitMediaRequest.class, KitPostRequest.class, KitPublicationRequest.class,
            KitSeriesRequest.class, ManualMetricsRequest.class, PasswordChangeRequest.class, PostCreateRequest.class,
            PublicationCreateRequest.class, PublicationItemRequest.class, PublicationMediaRequest.class,
            PublicationScheduleRequest.class, PublicationUpdateRequest.class, RoleCeilingRequest.class,
            SeriesCreateRequest.class);

    @Test
    void everyConstraintHasItsOwnMessageThatNeverEchoesTheValue() {
        List<String> messages = new ArrayList<>();
        try (ValidatorFactory factory = Validation.byDefaultProvider().configure()
                .messageInterpolator(new ParameterMessageInterpolator()).buildValidatorFactory()) {
            Validator validator = factory.getValidator();
            for (Class<?> type : REQUESTS) {
                BeanDescriptor bean = validator.getConstraintsForClass(type);
                for (PropertyDescriptor property : bean.getConstrainedProperties()) {
                    collect(messages, property.getConstraintDescriptors());
                    for (ContainerElementTypeDescriptor element : property.getConstrainedContainerElementTypes()) {
                        collect(messages, element.getConstraintDescriptors());
                    }
                }
            }
        }
        assertFalse(messages.isEmpty());
        assertEquals(List.of(), messages.stream()
                .filter(message -> message.startsWith("{jakarta.") || message.contains("validatedValue"))
                .toList());
    }

    private static void collect(List<String> messages, Set<ConstraintDescriptor<?>> constraints) {
        constraints.forEach(constraint -> messages.add(constraint.getMessageTemplate()));
    }
}
