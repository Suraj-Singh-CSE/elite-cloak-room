package com.elitecloakroom.api.web;

import java.io.IOException;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

/**
 * Errors that never reach Spring, such as a header that is too large. Tomcat would answer them with
 * its own HTML page.
 */
@Configuration(proxyBeanMethods = false)
class ServerErrorConfiguration {

    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> serverErrors(ProblemWriter writer) {
        return factory ->
                factory.addContextCustomizers(
                        context ->
                                context.getParent()
                                        .getPipeline()
                                        .addValve(new ProblemReportValve(writer)));
    }

    private static final class ProblemReportValve extends ErrorReportValve {

        private static final Logger log = LoggerFactory.getLogger(ProblemReportValve.class);

        private final ProblemWriter problemWriter;

        ProblemReportValve(ProblemWriter problemWriter) {
            this.problemWriter = problemWriter;
        }

        @Override
        protected void report(Request request, Response response, Throwable throwable) {
            // The same conditions as Tomcat's own page.
            if (response.getStatus() < 400
                    || response.getContentWritten() > 0
                    || !response.setErrorReported()) {
                return;
            }
            HttpStatus status = HttpStatus.resolve(response.getStatus());
            try {
                problemWriter.write(
                        request,
                        response,
                        status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status);
                response.finishResponse();
            } catch (IOException exception) {
                log.debug("The client closed the connection", exception);
            }
        }
    }
}
