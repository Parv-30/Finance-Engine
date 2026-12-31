package com.financeengine.repairscore;

import com.financeengine.engine.api.StepRepair;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Gives the application the score's model, and lets the score leave the repair's rules out. */
@TestConfiguration(proxyBeanMethods = false)
class ScoreSetup {

    @Bean
    @Primary
    ScoreModel scoreModel() {
        return new ScoreModel();
    }

    @Bean
    static BeanPostProcessor modelAloneRepair() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                return beanName.equals("navStepRepair") ? new ModelAlone((StepRepair) bean) : bean;
            }
        };
    }
}
