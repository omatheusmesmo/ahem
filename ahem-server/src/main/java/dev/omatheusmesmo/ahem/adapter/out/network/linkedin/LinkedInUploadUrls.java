package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.net.URI;

final class LinkedInUploadUrls {

    private LinkedInUploadUrls() {
    }

    /**
     * An upload URL on the API host follows the configured API base URL. Any other host is used as
     * LinkedIn returned it.
     */
    static String resolve(String uploadUrl, String apiBaseUrl) {
        URI remote = URI.create(uploadUrl);
        if (!"api.linkedin.com".equalsIgnoreCase(remote.getHost())) {
            return uploadUrl;
        }
        String path = remote.getRawPath() == null ? "" : remote.getRawPath();
        if (remote.getRawQuery() != null) {
            path = path + "?" + remote.getRawQuery();
        }
        return URI.create(apiBaseUrl).resolve(path).toString();
    }
}
