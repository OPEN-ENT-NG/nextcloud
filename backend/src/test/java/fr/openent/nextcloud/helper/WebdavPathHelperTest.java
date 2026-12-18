package fr.openent.nextcloud.helper;

import fr.openent.nextcloud.config.NextcloudConfig;
import io.vertx.core.json.JsonObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class WebdavPathHelperTest {

    private static final NextcloudConfig PROVIDER = new NextcloudConfig(new JsonObject()
            .put("endpoint", new JsonObject().put("webdav-api", "/remote.php/dav/files")));

    @Test
    public void roots() {
        assertEquals("/remote.php/dav/files/login", WebdavPathHelper.filesRoot(PROVIDER, "login"));
        assertEquals("/remote.php/dav/trashbin/login", WebdavPathHelper.trashbinRoot(PROVIDER, "login"));
    }

    @Test
    public void filesHrefBecomesRelative() {
        final String root = WebdavPathHelper.filesRoot(PROVIDER, "a1b2-c3d4");

        assertEquals("/Documents/test%20%25%20test.txt",
                WebdavPathHelper.relativize("/remote.php/dav/files/a1b2-c3d4/Documents/test%20%25%20test.txt", root));
        assertEquals("/Documents/", WebdavPathHelper.relativize("/remote.php/dav/files/a1b2-c3d4/Documents/", root));
        assertEquals("/", WebdavPathHelper.relativize("/remote.php/dav/files/a1b2-c3d4/", root));
        assertEquals("/", WebdavPathHelper.relativize("/remote.php/dav/files/a1b2-c3d4", root));
    }

    @Test
    public void encodedLoginAndSubPathInstallation() {
        final String root = WebdavPathHelper.filesRoot(PROVIDER, "jean.dupont@ac-test.fr");

        assertEquals("/Documents/a.txt",
                WebdavPathHelper.relativize("/remote.php/dav/files/jean.dupont%40ac-test.fr/Documents/a.txt", root));
        assertEquals("/Documents/a.txt",
                WebdavPathHelper.relativize("/nextcloud/remote.php/dav/files/jean.dupont@ac-test.fr/Documents/a.txt", root));
    }

    @Test
    public void loginInFileNameIsKept() {
        final String root = WebdavPathHelper.filesRoot(PROVIDER, "a1b2");

        assertEquals("/a1b2/report-a1b2.txt",
                WebdavPathHelper.relativize("/remote.php/dav/files/a1b2/a1b2/report-a1b2.txt", root));
    }

    @Test
    public void trashHrefBecomesRelative() {
        final String root = WebdavPathHelper.trashbinRoot(PROVIDER, "login");

        assertEquals("/trash/a.txt.d1700000000",
                WebdavPathHelper.relativize("/remote.php/dav/trashbin/login/trash/a.txt.d1700000000", root));
        // already relative (client output): unchanged
        assertEquals("/trash/a.txt.d1700000000", WebdavPathHelper.relativize("/trash/a.txt.d1700000000", root));
    }

    @Test
    public void hrefOutsideRootIsUnchanged() {
        assertEquals("/remote.php/dav/files/other/a.txt",
                WebdavPathHelper.relativize("/remote.php/dav/files/other/a.txt", WebdavPathHelper.filesRoot(PROVIDER, "login")));
    }
}
