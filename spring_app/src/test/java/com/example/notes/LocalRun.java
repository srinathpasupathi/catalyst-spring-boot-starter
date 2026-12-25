package com.example.notes;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.support.GenericApplicationContext;

/** Runs the app without Catalyst. Notes are kept in memory and lost on exit. */
public class LocalRun {

    public static void main(String[] args) {
        FakeCatalyst.start();
        Filter catalystHeaders = (request, response, chain) ->
                chain.doFilter(new HttpServletRequestWrapper((HttpServletRequest) request) {
                    @Override
                    public String getHeader(String name) {
                        String value = FakeCatalyst.REQUEST_HEADERS.get(name);
                        return value != null ? value : super.getHeader(name);
                    }
                }, response);
        new SpringApplicationBuilder(Application.class)
                .properties("server.address=127.0.0.1")
                .initializers(context -> ((GenericApplicationContext) context)
                        .registerBean("catalystHeaders", Filter.class, () -> catalystHeaders))
                .run(args);
    }
}
