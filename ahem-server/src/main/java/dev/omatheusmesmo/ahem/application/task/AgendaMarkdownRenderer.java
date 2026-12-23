package dev.omatheusmesmo.ahem.application.task;

import dev.omatheusmesmo.ahem.application.task.AgendaService.AgendaDay;
import dev.omatheusmesmo.ahem.application.task.AgendaService.AgendaPublication;
import dev.omatheusmesmo.ahem.application.task.AgendaService.AgendaView;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PostLink;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

public final class AgendaMarkdownRenderer {

    private AgendaMarkdownRenderer() {
    }

    public static String render(AgendaView view) {
        AgendaLanguage lang = view.language();
        StringBuilder out = new StringBuilder();
        out.append("# ").append(singleLine(view.seriesTitle())).append('\n');

        if (view.days().isEmpty()) {
            out.append('\n').append(lang.emptyMessage()).append('\n');
            return out.toString();
        }

        for (AgendaDay day : view.days()) {
            out.append('\n');
            out.append("## ").append(lang.dayHeading(day.date())).append('\n');
            out.append('\n');
            for (AgendaPublication entry : day.publications()) {
                appendPublication(out, entry, lang);
                for (ManualTask task : entry.openTasks()) {
                    appendTask(out, task, entry.publication().network());
                }
            }
        }
        return out.toString();
    }

    private static void appendPublication(StringBuilder out, AgendaPublication entry, AgendaLanguage lang) {
        Publication pub = entry.publication();
        boolean published = pub.status() == PublicationStatus.PUBLISHED;
        out.append(published ? "- [x] " : "- [ ] ");
        out.append(entry.localTime());
        out.append(" | ").append(lang.networkLabel(pub.network()));
        out.append(" | ").append(pub.format().name());
        if (entry.postTitle() != null && !entry.postTitle().isBlank()) {
            out.append(" | ").append(singleLine(entry.postTitle()));
        }
        out.append(" | ").append(lang.statusLabel(pub.status()));
        if (published && pub.postLink() != null) {
            out.append(" | ").append(singleLine(pub.postLink()));
        }
        out.append('\n');
    }

    private static void appendTask(StringBuilder out, ManualTask task, Network network) {
        out.append("  - [ ] ").append(singleLine(task.title()));
        if (task.instructions() != null && !task.instructions().isBlank()) {
            out.append(": ").append(singleLine(task.instructions()));
        }
        String link = PostLink.safe(network, task.link());
        if (link != null) {
            out.append(" (").append(singleLine(link)).append(')');
        }
        out.append('\n');
    }

    private static String singleLine(String text) {
        return text.replace('\r', ' ').replace('\n', ' ').trim();
    }
}
