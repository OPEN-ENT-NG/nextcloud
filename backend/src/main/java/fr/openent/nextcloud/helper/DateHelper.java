package fr.openent.nextcloud.helper;

import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class DateHelper {
    private static final Logger LOGGER = LoggerFactory.getLogger(DateHelper.class);

    public static final String NEXTCLOUD_FORMAT = "EEE, d MMM yyyy HH:mm:ss z";
    public static final String UTC_FORMAT = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'";

    private static SimpleDateFormat createSimpleDateFormat(String format) {
        SimpleDateFormat sdf = new SimpleDateFormat(format, Locale.ENGLISH);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf;
    }

    public static Date parseDate(String dateString, String format) {
        Date date = new Date();

        SimpleDateFormat sdf = createSimpleDateFormat(format);
        try {
            date = sdf.parse(dateString);
        } catch (ParseException e) {
            LOGGER.error("[Nextcloud@DateHelper::parseDate] Error when casting date: ", e);
        }

        return date;
    }

    public static String getDateString(Date date, String format) {
        SimpleDateFormat sdf = createSimpleDateFormat(format);
        return sdf.format(date);
    }
}
