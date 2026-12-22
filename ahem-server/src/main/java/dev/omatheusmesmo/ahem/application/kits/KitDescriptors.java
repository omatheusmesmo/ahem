package dev.omatheusmesmo.ahem.application.kits;

import java.util.List;

import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.KitAccountRequest;
import dev.omatheusmesmo.ahem.api.KitDescriptorRequest;
import dev.omatheusmesmo.ahem.api.KitImportPublicationResult;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.KitImportSkippedResult;
import dev.omatheusmesmo.ahem.api.KitItemRequest;
import dev.omatheusmesmo.ahem.api.KitMediaRequest;
import dev.omatheusmesmo.ahem.api.KitPostRequest;
import dev.omatheusmesmo.ahem.api.KitPublicationRequest;
import dev.omatheusmesmo.ahem.api.KitScanProblemResponse;
import dev.omatheusmesmo.ahem.api.KitSeriesRequest;
import dev.omatheusmesmo.ahem.domain.CalendarFinding;
import dev.omatheusmesmo.ahem.kit.KitAccountBinding;
import dev.omatheusmesmo.ahem.kit.KitDescriptor;
import dev.omatheusmesmo.ahem.kit.KitItemDescriptor;
import dev.omatheusmesmo.ahem.kit.KitMediaRef;
import dev.omatheusmesmo.ahem.kit.KitPostDescriptor;
import dev.omatheusmesmo.ahem.kit.KitProblem;
import dev.omatheusmesmo.ahem.kit.KitPublicationDescriptor;
import dev.omatheusmesmo.ahem.kit.KitPublicationFormat;
import dev.omatheusmesmo.ahem.kit.KitSeriesDescriptor;

final class KitDescriptors {

    private KitDescriptors() {
    }

    static KitDescriptor fromRequest(KitDescriptorRequest request) {
        List<KitAccountBinding> accounts = request.accounts().stream()
                .map(a -> new KitAccountBinding(a.network(), a.handle()))
                .toList();
        List<KitPostDescriptor> posts = request.posts().stream().map(KitDescriptors::fromPost).toList();
        KitSeriesRequest series = request.series();
        return new KitDescriptor(
                new KitSeriesDescriptor(series.slug(), series.title(), series.timezone(), series.aiGenerated()),
                posts,
                accounts);
    }

    private static KitPostDescriptor fromPost(KitPostRequest post) {
        List<KitPublicationDescriptor> publications = post.publications().stream()
                .map(KitDescriptors::fromPublication)
                .toList();
        return new KitPostDescriptor(
                post.kitFolder(),
                post.ordinal(),
                post.slug(),
                post.title(),
                post.plannedDate(),
                post.aiGenerated(),
                publications);
    }

    private static KitPublicationDescriptor fromPublication(KitPublicationRequest publication) {
        KitPublicationFormat format = KitPublicationFormat.valueOf(publication.format());
        List<KitItemDescriptor> items = publication.items().stream().map(KitDescriptors::fromItem).toList();
        return new KitPublicationDescriptor(
                publication.kitFolder(),
                0,
                format,
                publication.scheduledTime(),
                publication.aiGenerated(),
                items);
    }

    private static KitItemDescriptor fromItem(KitItemRequest item) {
        List<KitMediaRef> media = item.media().stream()
                .map(m -> new KitMediaRef(
                        m.relativePath() == null ? m.fileName() : m.relativePath(),
                        m.sha256(),
                        m.fileName() == null ? "media" : m.fileName(),
                        m.altText()))
                .toList();
        return new KitItemDescriptor(item.position(), item.title(), item.text(), media, item.altText());
    }

    static KitDescriptorRequest toRequest(KitDescriptor descriptor) {
        KitSeriesDescriptor series = descriptor.series();
        List<KitPostRequest> posts = descriptor.posts().stream().map(KitDescriptors::toPost).toList();
        List<KitAccountRequest> accounts = descriptor.accounts().stream()
                .map(a -> new KitAccountRequest(a.network(), a.handle()))
                .toList();
        return new KitDescriptorRequest(
                new KitSeriesRequest(series.slug(), series.title(), series.timezone(), series.aiGenerated()),
                posts,
                accounts);
    }

    private static KitPostRequest toPost(KitPostDescriptor post) {
        List<KitPublicationRequest> publications = post.publications().stream()
                .map(KitDescriptors::toPublication)
                .toList();
        return new KitPostRequest(
                post.kitFolder(),
                post.ordinal(),
                post.slug(),
                post.title(),
                post.plannedDate(),
                post.aiGenerated(),
                publications);
    }

    private static KitPublicationRequest toPublication(KitPublicationDescriptor publication) {
        List<KitItemRequest> items = publication.items().stream().map(KitDescriptors::toItem).toList();
        return new KitPublicationRequest(
                publication.kitFolder(),
                publication.format().name(),
                publication.scheduledTime(),
                publication.aiGenerated(),
                items);
    }

    private static KitItemRequest toItem(KitItemDescriptor item) {
        List<KitMediaRequest> media = item.media().stream()
                .map(m -> new KitMediaRequest(m.sha256(), m.relativePath(), m.fileName(), m.altText()))
                .toList();
        return new KitItemRequest(item.position(), item.title(), item.text(), media, item.altText());
    }

    static KitImportResponse toResponse(
            List<KitImportPublicationResult> created,
            List<KitImportPublicationResult> updated,
            List<KitImportSkippedResult> skipped,
            List<KitProblem> scanProblems,
            List<CalendarFinding> calendarFindings) {
        List<KitScanProblemResponse> problems = scanProblems.stream()
                .map(p -> new KitScanProblemResponse(p.kind().name(), p.path(), p.message()))
                .toList();
        List<CalendarFindingResponse> findings = calendarFindings.stream()
                .map(f -> new CalendarFindingResponse(
                        f.rule().name(),
                        f.severity().name(),
                        f.date(),
                        f.publicationIds(),
                        f.message()))
                .toList();
        return new KitImportResponse(created, updated, skipped, problems, findings);
    }
}
