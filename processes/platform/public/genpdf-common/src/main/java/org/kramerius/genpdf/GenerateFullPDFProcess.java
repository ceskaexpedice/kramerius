package org.kramerius.genpdf;

import com.google.inject.Guice;
import com.google.inject.Injector;
import com.lowagie.text.DocumentException;
import cz.incad.kramerius.document.guice.DocumentServiceModule;
import cz.incad.kramerius.fedora.RepoModule;
import cz.incad.kramerius.pdf.OutOfRangeException;
import cz.incad.kramerius.pdf.guice.PDFModule;
import cz.incad.kramerius.SolrAccess;
import cz.incad.kramerius.processes.notifications.GenerationNotification;
import cz.incad.kramerius.processes.notifications.GenerationNotificationDispatcher;
import cz.incad.kramerius.processes.notifications.GenerationMetadata;
import cz.incad.kramerius.service.guice.I18NModule;
import cz.incad.kramerius.solr.SolrModule;
import cz.incad.kramerius.statistics.NullStatisticsModule;
import cz.incad.kramerius.utils.conf.KConfiguration;
import cz.inovatika.dochub.guice.DocHubModule;
import org.ceskaexpedice.processplatform.api.annotations.IsRequired;
import org.ceskaexpedice.processplatform.api.annotations.ParameterName;
import org.ceskaexpedice.processplatform.api.annotations.ProcessMethod;
import org.ceskaexpedice.processplatform.api.context.PluginContext;
import org.ceskaexpedice.processplatform.api.context.PluginContextHolder;
import org.kramerius.genpdf.impl.GenerateFullPDFServiceImpl;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.logging.Logger;

public class GenerateFullPDFProcess {

    public static final String GENERATE_PDF_TEXT_KEY = "generate.pdf.text";
    public static final String GENERATE_PDF_SUBJECT_KEY = "generate.pdf.subject";
    public static final String GENERATE_PDF_EMAIL_SENDER_KEY = "generate.pdf.email.sender";
    public static final String GENERATE_PDF_EMAIL_BODY_KEY = "generate.pdf.email.body";

    public static Logger LOGGER = Logger.getLogger(GenerateFullPDFProcess.class.getName());

    @ProcessMethod
    public static void generate(
            @ParameterName("pid") @IsRequired String pid,
            @ParameterName("user") @IsRequired String user,
            @ParameterName("roles") @IsRequired String roles,
            @ParameterName("providedByLicense") String providedByLicenses,
            @ParameterName("locale") String locale,
            @ParameterName("email") String email,
            @ParameterName("notificationMode") String notificationMode,
            @ParameterName("notificationCallbackUrl") String notificationCallbackUrl,
            @ParameterName("notificationSource") String notificationSource
    ) {
        execute(pid, user, roles, providedByLicenses, locale, email, notificationMode, notificationCallbackUrl, notificationSource, false);
    }

    @ProcessMethod
    public static void generateAltoTextOnly(
            @ParameterName("pid") @IsRequired String pid,
            @ParameterName("user") @IsRequired String user,
            @ParameterName("roles") @IsRequired String roles,
            @ParameterName("providedByLicense") String providedByLicenses,
            @ParameterName("locale") String locale,
            @ParameterName("email") String email,
            @ParameterName("notificationMode") String notificationMode,
            @ParameterName("notificationCallbackUrl") String notificationCallbackUrl,
            @ParameterName("notificationSource") String notificationSource
    ) {
        execute(pid, user, roles, providedByLicenses, locale, email, notificationMode, notificationCallbackUrl, notificationSource, true);
    }

    private static void execute(
            @ParameterName("pid") @IsRequired String pid,
            @ParameterName("user") @IsRequired String user,
            @ParameterName("roles") @IsRequired String roles,
            @ParameterName("providedByLicense") String providedByLicenses,
            @ParameterName("locale") String locale,
            @ParameterName("email") String email,
            @ParameterName("notificationMode") String notificationMode,
            @ParameterName("notificationCallbackUrl") String notificationCallbackUrl,
            @ParameterName("notificationSource") String notificationSource,
            boolean textOnly
    ) {

        LOGGER.info(textOnly ? "Generating PDF from ALTO text only" : "Generating PDF");
        LOGGER.info("pid: " + pid);
        LOGGER.info("user: " + user);
        LOGGER.info("roles: " + roles);
        LOGGER.info("locale: " + locale);
        LOGGER.info("email: " + email);
        LOGGER.info("providedByLicense: " + providedByLicenses);
        LOGGER.info("notificationMode:" + notificationMode);
        LOGGER.info("notificationCallbackUrl:" + notificationCallbackUrl);
        LOGGER.info("notificationSource:" + notificationSource);


        System.setProperty(ArgumentLocalesProvider.LOCALE_PROPERTY_KEY, locale);

        System.setProperty("user.uid", user);
        System.setProperty("user.roles", roles);
        System.setProperty("user.providedByLicense", providedByLicenses);
        System.setProperty("date", new SimpleDateFormat("yyyy-MM-dd").format(new Date()));

        Injector injector = Guice.createInjector(
                new DocHubModule(),
                new SolrModule(),
                new RepoModule(),
                new NullStatisticsModule(),
                new PDFModule(),
                new ProcessModule(),
                new DocumentServiceModule(),
                new I18NModule()
        );

        GenerateFullPDFService serv = injector.getInstance(GenerateFullPDFService.class);
        try {

            //String pid, String user, String providedByLicense
            PluginContext pluginContext = PluginContextHolder.getContext();
            if (textOnly) {
                pluginContext.updateProcessName("Generování PDF pouze z pozicovaného ALTO textu, PID " + pid);
            } else {
                pluginContext.updateProcessName(String.format("Generování pdf pro  %s, pid %s, pod licencí %s, jazyková mutace %s", user, pid, providedByLicenses, locale));
            }

            String token = textOnly
                    ? serv.generateAltoTextOnly(pid, user)
                    : serv.generate(pid, user, providedByLicenses);


            String api = KConfiguration.getInstance().getConfiguration().getString("api.client.point");
            String link = String.format("%s/%s/%s/pdf", api, "userrequests/userspace", token);
            String clientBaseUrl = KConfiguration.getInstance().getConfiguration().getString("client", "");
            while (clientBaseUrl.endsWith("/")) clientBaseUrl = clientBaseUrl.substring(0, clientBaseUrl.length() - 1);
            String clientUrl = clientBaseUrl.isEmpty() ? "" : clientBaseUrl + "/uuid/" + pid;
            org.json.JSONObject metadata;
            try {
                metadata = GenerationMetadata.fromSolrResponse(
                        injector.getInstance(com.google.inject.Key.get(SolrAccess.class, com.google.inject.name.Names.named("new-index")))
                                .getJSONSolrDataByPid(pid),
                        pid
                );
            } catch (IOException e) {
                LOGGER.warning("Generated PDF is ready, but its bibliographic metadata could not be loaded for the completion notification: "
                        + e.getMessage());
                metadata = new org.json.JSONObject().put("title", pid);
            }
            GenerationNotificationDispatcher.notify(
                    new GenerationNotification.Builder()
                            .pid(pid)
                            .user(user)
                            .email(email)
                            .documentType("pdf")
                            .filename(pid + ".pdf")
                            .downloadToken(token)
                            .downloadUrl(link)
                            .title(metadata.optString("title", pid))
                            .author(metadata.optString("author", ""))
                            .publisher(metadata.optString("publisher", ""))
                            .publicationPlace(metadata.optString("publicationPlace", ""))
                            .year(metadata.optString("year", ""))
                            .clientUrl(clientUrl)
                            .source(notificationSource != null ? notificationSource : "genpdf")
                            .build(),
                    notificationMode,
                    notificationCallbackUrl,
                    new GenerationNotificationDispatcher.LocalMailConfiguration(
                            GENERATE_PDF_EMAIL_SENDER_KEY,
                            GENERATE_PDF_SUBJECT_KEY,
                            GENERATE_PDF_EMAIL_BODY_KEY,
                            GENERATE_PDF_TEXT_KEY,
                            null,
                            "V\u00e1\u0161 PDF export je p\u0159ipraven",
                            "Dobr\u00fd den,\n\nV\u00e1\u0161 PDF export je p\u0159ipraven ke sta\u017een\u00ed.\n\n"
                                    + "Informace o d\u00edle:\n$metadata$\n\n"
                                    + "$if(statusUrl)$- Otev\u0159\u00edt pr\u016fvodku a st\u00e1hnout soubor: $statusUrl$$else$- Pro sta\u017een\u00ed p\u0159ejd\u011bte na pr\u016fvodku z potvrzovac\u00edho e-mailu a p\u0159ihlaste se.$endif$\n\n"
                                    + "$if(clientUrl)$- D\u00edlo v digit\u00e1ln\u00ed knihovn\u011b: $clientUrl$$endif$\n"
                                    + "- PID: $pid$\n\nKramerius"
                    ),
                    serv::sendEmailNotification
            );
        } catch (DocumentException e) {
            throw new RuntimeException(e);
        } catch (IOException e) {
            throw new RuntimeException(e);
        } catch (OutOfRangeException e) {
            throw new RuntimeException(e);
        }
    }

}
