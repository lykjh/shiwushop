package com.shiwushop.support;

import com.shiwushop.common.auth.BrowserFlow;
import com.shiwushop.user.auth.JwtLogin;
import com.shiwushop.user.auth.LoginSessions;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConstructorArgumentValues.ValueHolder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.util.List;

@TestConfiguration(proxyBeanMethods = false)
public class WallClockAuthentication {
    @Bean
    static BeanFactoryPostProcessor useWallClockForAuthentication() {
        return factory -> {
            // Redis PEXPIREAT uses wall time even when a business test advances its clock.
            Clock clock = Clock.systemUTC();
            for (var type : List.of(JwtLogin.class, LoginSessions.class, BrowserFlow.class)) {
                for (String name : factory.getBeanNamesForType(type, false, false)) {
                    factory.getBeanDefinition(name).getConstructorArgumentValues()
                            .addGenericArgumentValue(new ValueHolder(clock, Clock.class.getName()));
                }
            }
        };
    }
}
