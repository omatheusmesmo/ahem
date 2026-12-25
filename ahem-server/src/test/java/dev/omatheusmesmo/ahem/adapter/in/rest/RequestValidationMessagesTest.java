package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.metadata.BeanDescriptor;
import jakarta.validation.metadata.ConstraintDescriptor;
import jakarta.validation.metadata.ContainerElementTypeDescriptor;
import jakarta.validation.metadata.PropertyDescriptor;

import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.api.ApiKeyCreateRequest;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import dev.omatheusmesmo.ahem.api.BulkApproveRequest;
import dev.omatheusmesmo.ahem.api.CompositionApplyRequest;
import dev.omatheusmesmo.ahem.api.CompositionOverride;
import dev.omatheusmesmo.ahem.api.CompositionRequest;
import dev.omatheusmesmo.ahem.api.CompositionTargetRequest;
import dev.omatheusmesmo.ahem.api.InvitationCreateRequest;
import dev.omatheusmesmo.ahem.api.KitAccountRequest;
import dev.omatheusmesmo.ahem.api.KitCompositionRequest;
import dev.omatheusmesmo.ahem.api.KitCompositionTargetRequest;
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
import dev.omatheusmesmo.ahem.api.SeriesShiftRequest;
import dev.omatheusmesmo.ahem.api.SeriesUpdateRequest;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.kit.KitPublicationFormat;

class RequestValidationMessagesTest {

    private static final List<Class<?>> REQUESTS = List.of(ApiKeyCreateRequest.class,
            ApplyDefaultSlotsRequest.class, BulkApproveRequest.class, InvitationCreateRequest.class,
            KitAccountRequest.class, KitDescriptorRequest.class, KitImportPathRequest.class, KitImportRequest.class,
            KitItemRequest.class, KitMediaRequest.class, KitPostRequest.class, KitPublicationRequest.class,
            KitSeriesRequest.class, ManualMetricsRequest.class, PasswordChangeRequest.class, PostCreateRequest.class,
            PublicationCreateRequest.class, PublicationItemRequest.class, PublicationMediaRequest.class,
            PublicationScheduleRequest.class, PublicationUpdateRequest.class, RoleCeilingRequest.class,
            SeriesCreateRequest.class, SeriesUpdateRequest.class, SeriesShiftRequest.class, CompositionApplyRequest.class,
            CompositionRequest.class,
            CompositionTargetRequest.class, CompositionOverride.class, KitCompositionRequest.class,
            KitCompositionTargetRequest.class);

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

    @Test
    void theAcceptedFormatsFollowTheirEnums() throws NoSuchFieldException {
        Pattern kit = KitPublicationRequest.class.getDeclaredField("format").getAnnotation(Pattern.class);
        assertEquals(names(KitPublicationFormat.values(), "|"), kit.regexp());
        assertEquals("must be one of " + names(KitPublicationFormat.values(), ", "), kit.message());
        NotBlank publication = PublicationCreateRequest.class.getDeclaredField("format").getAnnotation(NotBlank.class);
        assertEquals("is required: one of " + names(PublicationFormat.values(), ", "), publication.message());
    }

    private static String names(Enum<?>[] values, String separator) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.joining(separator));
    }

    private static void collect(List<String> messages, Set<ConstraintDescriptor<?>> constraints) {
        constraints.forEach(constraint -> messages.add(constraint.getMessageTemplate()));
    }
}
