package dev.omatheusmesmo.ahem.adapter.in.web;

import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

final class UiTemplateSupport {

    private UiTemplateSupport() {
    }

    static TemplateInstance withCsrf(TemplateInstance page, RoutingContext routingContext, UiCsrf csrf) {
        return page.data("csrfToken", csrf.token(routingContext));
    }
}
