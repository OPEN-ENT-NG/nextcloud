package fr.openent.nextcloud.helper;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.core.constants.Field;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Turns the hrefs returned by WebDAV ({@code /remote.php/dav/files/<login>/Documents/a.txt}) into paths relative to the
 * user's root ({@code /Documents/a.txt}), so that clients never have to know the user's Nextcloud login, which may
 * differ from the ENT user identifier (OAuth2 identity).
 */
public class WebdavPathHelper {

    private WebdavPathHelper() { throw new IllegalStateException("Helper WebdavPath class"); }

    /**
     * @param provider Nextcloud provider
     * @param login    Nextcloud login of the user, as used in WebDAV paths
     * @return root of the user's files, e.g. {@code /remote.php/dav/files/<login>}
     */
    public static String filesRoot(NextcloudConfig provider, String login) {
        return stripTrailingSlash(provider.webdavEndpoint()) + "/" + login;
    }

    /**
     * @param provider Nextcloud provider
     * @param login    Nextcloud login of the user, as used in WebDAV paths
     * @return root of the user's trash bin, e.g. {@code /remote.php/dav/trashbin/<login>}
     */
    public static String trashbinRoot(NextcloudConfig provider, String login) {
        return provider.webdavEndpoint().replace(Field.FILES, "") + Field.TRASHBIN + "/" + login;
    }

    /**
     * Remove the root from a WebDAV href. The login may appear encoded in the href, and Nextcloud may be installed in a
     * sub path (e.g. {@code /nextcloud/remote.php/...}). The encoding of the rest of the href is kept.
     *
     * @param href WebDAV href
     * @param root root as given by {@link #filesRoot} or {@link #trashbinRoot}, with a raw login
     * @return the path relative to the root, starting with "/" ("/" for the root itself), or the href unchanged if it is
     * not under the root
     */
    public static String relativize(String href, String root) {
        if (href == null || root == null) {
            return href;
        }
        final int loginIndex = root.lastIndexOf('/') + 1;
        final String encodedRoot = root.substring(0, loginIndex) + encodeSegment(root.substring(loginIndex));
        for (String candidate : new String[]{root, encodedRoot}) {
            final int index = href.indexOf(candidate + "/");
            if (index >= 0) {
                return href.substring(index + candidate.length());
            }
            if (href.endsWith(candidate)) {
                return "/";
            }
        }
        return href;
    }

    private static String encodeSegment(String segment) {
        try {
            return URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return segment;
        }
    }

    private static String stripTrailingSlash(String value) {
        return value != null && value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
