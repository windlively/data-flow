package ink.windlively.dataflow.datasource;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;

import java.lang.reflect.Method;

@Aspect
@Slf4j
public class DataSourceDetermineAspect {

    private final DynamicDataSource dynamicDataSource;

    public DataSourceDetermineAspect(DynamicDataSource dynamicDataSource) {
        this.dynamicDataSource = dynamicDataSource;
    }

    // 动态切换数据源
    @Around("@annotation(ink.windlively.dataflow.datasource.SwitchSource)")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        MethodSignature methodSignature = (MethodSignature) joinPoint.getSignature();
        Method method = methodSignature.getMethod();
        SwitchSource switchSource = method.getAnnotation(SwitchSource.class);
        String name = switchSource.value().value();
        // 如果name项不为空, 则使用name指定的数据源
        if(!"".equals(switchSource.name()))
            name = switchSource.name();
        String previous = dynamicDataSource.getLookupKey();
        dynamicDataSource.changeLookupKey(name);
        try {
            return joinPoint.proceed();
        } finally {
            dynamicDataSource.changeLookupKey(previous);
        }
    }
}
