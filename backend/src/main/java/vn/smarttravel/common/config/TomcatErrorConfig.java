package vn.smarttravel.common.config;

import org.apache.catalina.Container;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.Valve;
import org.apache.catalina.core.StandardHost;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.smarttravel.common.error.ProblemDetailErrorReportValve;

/** Lỗi ở tầng Tomcat (trước khi vào Spring) cũng trả ProblemDetail, không trả trang HTML lộ phiên bản server. */
@Configuration
public class TomcatErrorConfig {

    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> problemDetailErrorReportValve() {
        return factory -> factory.addContextCustomizers(context ->
            // Host đã có ErrorReportValve mặc định khi context bắt đầu start: thay bằng valve của mình.
            context.addLifecycleListener(event -> {
                if (!Lifecycle.BEFORE_START_EVENT.equals(event.getType())) return;
                Container parent = context.getParent();
                if (!(parent instanceof StandardHost host)) return;
                // Duyệt hết pipeline: gỡ mọi ErrorReportValve khác (kể cả cái host thêm lại sau khi restart),
                // chỉ thêm valve của mình nếu chưa có.
                boolean present = false;
                for (Valve v : host.getPipeline().getValves()) {
                    if (v instanceof ProblemDetailErrorReportValve) present = true;
                    else if (v instanceof ErrorReportValve) host.getPipeline().removeValve(v);
                }
                if (!present) host.getPipeline().addValve(new ProblemDetailErrorReportValve());
            }));
    }
}
