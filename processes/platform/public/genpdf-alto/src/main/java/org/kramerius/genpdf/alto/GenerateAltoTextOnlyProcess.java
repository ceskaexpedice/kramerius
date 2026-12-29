package org.kramerius.genpdf.alto;

import org.ceskaexpedice.processplatform.api.annotations.IsRequired;
import org.ceskaexpedice.processplatform.api.annotations.ParameterName;
import org.ceskaexpedice.processplatform.api.annotations.ProcessMethod;
import org.kramerius.genpdf.GenerateFullPDFProcess;

public class GenerateAltoTextOnlyProcess {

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
        GenerateFullPDFProcess.generateAltoTextOnly(
                pid,
                user,
                roles,
                providedByLicenses,
                locale,
                email,
                notificationMode,
                notificationCallbackUrl,
                notificationSource
        );
    }
}
