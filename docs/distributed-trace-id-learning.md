# 自定义分布式链路追踪ID

## 介绍

微服务架构已成为当代软件开发的一项重要趋势，它通过将复杂的单体应用拆分成更小、更易于管理和扩展的服务来提高系统的灵活性和可维护性。然而，微服务架构也带来了新的挑战：在一个请求涉及到几十个服务的调用也是很常见的，当这个请求出现问题进行排查时，要判断哪些服务调用属于同一个请求是非常困难的。

分布式链路ID（Distributed Tracing ID）的作用：

- **跟踪请求流程**：将一个请求经过的所有服务连接起来，形成一个完整的链路图，追踪请求的整个流程
- **性能监控**：分析请求链路中各环节的处理时间，识别系统性能瓶颈
- **故障定位**：在发生错误或异常时，快速定位问题发生的服务和位置
- **审计和安全**：为每个请求提供一个唯一标识，便于追踪和分析

在本系统中，链路追踪的实现思路是：在请求入口（业务网关 Gateway）生成一个全局唯一的 `traceId`，然后通过 HTTP Header 向下游微服务传递，同时结合 SkyWalking 的 `skyWalkingTraceId` 实现双链路ID追踪。

---

## 整体架构

链路追踪在本系统中的完整流转流程如下：

```
客户端请求
    │
    ▼
┌─────────────────────────────────────────┐
│  Gateway 网关层                          │
│  RequestValidationFilter                │
│  ① 生成 traceId（UidGenerator）          │
│  ② 放入 MDC / BaseParameterHolder       │
│  ③ 写入 HTTP Header 向下游传递            │
│  ④ MdcSubscriber 获取 skyWalkingTraceId  │
└─────────────────────────────────────────┘
    │ HTTP Header: traceId, gray
    ▼
┌─────────────────────────────────────────┐
│  下游微服务层                             │
│  BaseParameterFilter                    │
│  ① 从 Header 取出 traceId               │
│  ② 放入 MDC / BaseParameterHolder       │
│  SkyWalkingFilter                       │
│  ③ 获取 SkyWalking 原生 traceId          │
│  ④ 放入 MDC / BaseParameterHolder       │
└─────────────────────────────────────────┘
    │ Feign 调用
    ▼
┌─────────────────────────────────────────┐
│  FeignRequestInterceptor                │
│  ① 从当前 Request Header 取出 traceId    │
│  ② 放入 Feign Request Header 继续传递    │
└─────────────────────────────────────────┘
    │ 异步线程池
    ▼
┌─────────────────────────────────────────┐
│  BaseThreadPool / BusinessThreadPool    │
│  ① 提交任务前保存 MDC 上下文              │
│  ② 子线程中恢复 MDC 上下文               │
│  ③ 任务执行完毕后清理上下文               │
└─────────────────────────────────────────┘
    │ 日志输出
    ▼
┌─────────────────────────────────────────┐
│  Log4j2 日志层                           │
│  log4j2.xml 配置 %X{traceId}            │
│  BaseJsonLayout 输出 traceId 到 JSON 日志│
│  DamaiJsonLayout 发送到 ELK              │
└─────────────────────────────────────────┘
```

---

## 常量定义

> 文件路径：`damai-common/src/main/java/com/damai/constant/Constant.java`

系统中与链路追踪相关的常量统一定义在 `Constant` 类中：

```java
public class Constant {
    
    /**
     * 链路id
     * */
    public static final String TRACE_ID = "traceId";
    
    public static final String GRAY_PARAMETER = "gray";
    
    public static final String CODE = "code";
    
    public static final String USER_ID = "userId";
    
    public static final String SKY_WALKING_TRACE_ID = "skyWalkingTraceId";
}
```

- `TRACE_ID`：自定义的分布式链路ID的 key，值为 `"traceId"`
- `SKY_WALKING_TRACE_ID`：SkyWalking 原生链路ID的 key，值为 `"skyWalkingTraceId"`
- `GRAY_PARAMETER`：灰度标识，也会随链路传递

---

## 线程绑定工具 - BaseParameterHolder

> 文件路径：`damai-common/src/main/java/com/damai/threadlocal/BaseParameterHolder.java`

`BaseParameterHolder` 是整个链路追踪的核心工具类，通过 `ThreadLocal` 在当前线程中存储和传递链路相关参数（如 `traceId`、`gray`、`userId` 等）。

```java
public class BaseParameterHolder {
    
    private static final ThreadLocal<Map<String, String>> THREAD_LOCAL_MAP = new ThreadLocal<>();
    
    public static void setParameter(String name, String value) {
        Map<String, String> map = THREAD_LOCAL_MAP.get();
        if (map == null) {
            map = new HashMap<>(64);
        }
        map.put(name, value);
        THREAD_LOCAL_MAP.set(map);
    }
    
    public static String getParameter(String name) {
        return Optional.ofNullable(THREAD_LOCAL_MAP.get()).map(map -> map.get(name)).orElse(null);
    }
    
    public static void removeParameter(String name) {
        Map<String, String> map = THREAD_LOCAL_MAP.get();
        if (map != null) {
            map.remove(name);
        }
    }
    
    public static Map<String, String> getParameterMap() {
        Map<String, String> map = THREAD_LOCAL_MAP.get();
        if (map == null) {
            map = new HashMap<>(64);
        }
        return map;
    }
    
    public static void setParameterMap(Map<String, String> map) {
        THREAD_LOCAL_MAP.set(map);
    }
    
    public static void removeParameterMap(){
        THREAD_LOCAL_MAP.remove();
    }
}
```

**核心方法说明**：

| 方法 | 说明 |
|------|------|
| `setParameter(name, value)` | 向当前线程的 Map 中存入键值对 |
| `getParameter(name)` | 从当前线程的 Map 中获取值 |
| `removeParameter(name)` | 从当前线程的 Map 中移除指定 key |
| `getParameterMap()` | 获取当前线程的整个 Map（用于跨线程传递） |
| `setParameterMap(map)` | 设置整个 Map 到当前线程（用于子线程接收父线程上下文） |
| `removeParameterMap()` | 清除当前线程的 ThreadLocal |

---

## Gateway 网关层 - 链路ID的生成与传递

### 引入 SkyWalking 的相关依赖

> 文件路径：`damai-server/damai-gateway-service/pom.xml`

```xml
<dependency>
    <groupId>org.apache.skywalking</groupId>
    <artifactId>apm-toolkit-trace</artifactId>
    <version>${skywalking.apm-toolkit-trace.version}</version>
</dependency>
<dependency>
    <groupId>org.apache.skywalking</groupId>
    <artifactId>apm-toolkit-log4j-2.x</artifactId>
    <version>${skywalking.apm-toolkit-log4j-2.x.version}</version>
</dependency>
```

版本定义在根 `pom.xml` 中：

```xml
<skywalking.apm-toolkit-trace.version>9.4.0</skywalking.apm-toolkit-trace.version>
<skywalking.apm-toolkit-log4j-2.x.version>9.4.0</skywalking.apm-toolkit-log4j-2.x.version>
```

### RequestValidationFilter - 网关全局过滤器

> 文件路径：`damai-server/damai-gateway-service/src/main/java/com/damai/filter/RequestValidationFilter.java`

这是网关层最核心的过滤器，实现了 Spring Cloud Gateway 的 `GlobalFilter` 接口，负责：
1. **生成全局唯一 traceId**
2. **将 traceId 放入 MDC 和 BaseParameterHolder**
3. **通过 HTTP Header 向下游微服务传递**

#### 关键代码 - doFilter 方法

```java
@Component
@Slf4j
public class RequestValidationFilter implements GlobalFilter, Ordered {

    @Autowired
    private UidGenerator uidGenerator;

    @Override
    public Mono<Void> filter(final ServerWebExchange exchange, final GatewayFilterChain chain) {
        // ... 限流逻辑
        return doFilter(exchange, chain);
    }
    
    public Mono<Void> doFilter(final ServerWebExchange exchange, final GatewayFilterChain chain){
        ServerHttpRequest request = exchange.getRequest();
        // ① 尝试从请求头获取 traceId（外部传入）
        String traceId = request.getHeaders().getFirst(TRACE_ID);
        String gray = request.getHeaders().getFirst(GRAY_PARAMETER);
        
        // ② 如果没有 traceId，则使用 UidGenerator 生成全局唯一ID
        if (StringUtil.isEmpty(traceId)) {
            traceId = String.valueOf(uidGenerator.getUid());
        }
        
        // ③ 放入 MDC，使日志中可以打印 traceId
        MDC.put(TRACE_ID, traceId);
        
        // ④ 构建 Header Map，准备向下游传递
        Map<String, String> headMap = new HashMap<>(8);
        headMap.put(TRACE_ID, traceId);
        headMap.put(GRAY_PARAMETER, gray);
        
        // ⑤ 放入 BaseParameterHolder，方便在当前线程中随时获取
        BaseParameterHolder.setParameter(TRACE_ID, traceId);
        BaseParameterHolder.setParameter(GRAY_PARAMETER, gray);
        
        // 根据请求类型分别处理
        MediaType contentType = request.getHeaders().getContentType();
        if (Objects.nonNull(contentType) && contentType.toString().toLowerCase()
                .contains(MediaType.APPLICATION_JSON_VALUE.toLowerCase())) {
            return readBody(exchange, chain, headMap);
        } else {
            // ...
            return chain.filter(exchange);
        }
    }
}
```

**关键流程说明**：

1. **traceId 生成策略**：优先从请求头中获取 `traceId`（支持外部传入），如果没有则使用 `UidGenerator`（百度 uid-generator）生成全局唯一的分布式ID
2. **MDC 存储**：通过 `MDC.put(TRACE_ID, traceId)` 将 traceId 放入 SLF4J 的 MDC 中，这样在日志输出时可以使用 `%X{traceId}` 来打印
3. **Header 传递**：将 traceId 放入 `headMap`，随后通过 `decorateHead` 方法设置到下游请求的 Header 中
4. **ThreadLocal 存储**：通过 `BaseParameterHolder.setParameter` 将 traceId 存入 ThreadLocal，方便当前线程随时获取

#### 关键代码 - decorateHead 方法

```java
/**
 * 将网关层request请求头中的重要参数传递给后续的微服务中
 */
private ServerHttpRequestDecorator decorateHead(ServerWebExchange exchange, HttpHeaders headers, 
        CachedBodyOutputMessage outputMessage, RequestTemporaryWrapper requestTemporaryWrapper, 
        Map<String,String> headMap){
    return new ServerHttpRequestDecorator(exchange.getRequest()){
        @Override
        public HttpHeaders getHeaders() {
            long contentLength = headers.getContentLength();
            HttpHeaders newHeaders = new HttpHeaders();
            newHeaders.putAll(headers);
            Map<String, String> map = requestTemporaryWrapper.getMap();
            if (CollectionUtil.isNotEmpty(map)) {
                newHeaders.setAll(map);
            }
            // 将 traceId 等参数设置到新的请求头中
            if (CollectionUtil.isNotEmpty(headMap)) {
                newHeaders.setAll(headMap);
            }
            if (contentLength > 0){
                newHeaders.setContentLength(contentLength);
            } else {
                newHeaders.set(HttpHeaders.TRANSFER_ENCODING, "chunked");
            }
            // 确保 MDC 中也有 traceId（WebFlux 线程切换场景）
            if (CollectionUtil.isNotEmpty(headMap) && StringUtil.isNotEmpty(headMap.get(TRACE_ID))) {
                MDC.put(TRACE_ID, headMap.get(TRACE_ID));
            }
            return newHeaders;
        }

        @Override
        public Flux<DataBuffer> getBody() {
            return outputMessage.getBody();
        }
    };
}
```

这个方法通过 `ServerHttpRequestDecorator` 装饰器模式重写 `getHeaders()`，在返回的新请求头中加入 `traceId`、`gray` 等参数，从而在请求转发到下游微服务时自动携带这些链路信息。

### MdcSubscriber - WebFlux 环境获取 SkyWalking TraceId

> 文件路径：`damai-server/damai-gateway-service/src/main/java/com/damai/sky/MdcSubscriber.java`

由于 Spring Cloud Gateway 基于 WebFlux（响应式编程），线程频繁切换，传统的 ThreadLocal 无法直接传递 SkyWalking 的 traceId。`MdcSubscriber` 通过实现 Reactor 的 `CoreSubscriber` 接口，从 Reactor Context 中提取 SkyWalking 的 traceId。

```java
@Slf4j
public class MdcSubscriber implements CoreSubscriber {

    private static final String SKYWALKING_CTX_SNAPSHOT = "SKYWALKING_CONTEXT_SNAPSHOT";

    private final CoreSubscriber<Object> actual;

    public MdcSubscriber(CoreSubscriber<Object> actual) {
        this.actual = actual;
    }

    @Override
    public void onNext(Object o) {
        Context c = actual.currentContext();
        Optional<String> traceIdOptional = Optional.empty();
        // 从 Reactor Context 中获取 SkyWalking 上下文快照
        if (!c.isEmpty() && c.hasKey(SKYWALKING_CTX_SNAPSHOT)) {
            Object object = c.get(SKYWALKING_CTX_SNAPSHOT);
            // 通过反射获取 traceId 字段
            Object traceId = findField(object, TRACE_ID);
            String ids = JSON.toJSONString(traceId);
            traceIdOptional = Optional.ofNullable(ids)
                    .map(JSON::parseObject)
                    .map(t -> t.get("id"))
                    .map(Object::toString);
        }
        // 放入 MDC
        MDC.put(SKY_WALKING_TRACE_ID, traceIdOptional.orElse("N/A"));
        actual.onNext(o);
    }

    private static Object findField(Object object, String field) {
        if (object == null) {
            return null;
        }
        try {
            Class<?> aClass = object.getClass();
            Field mValuesField = aClass.getDeclaredField(field);
            mValuesField.setAccessible(true);
            return mValuesField.get(object);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
```

**核心逻辑**：
1. SkyWalking Agent 会将其上下文快照存入 Reactor 的 `Context` 中，key 为 `SKYWALKING_CONTEXT_SNAPSHOT`
2. 通过反射从快照对象中提取 `traceId` 字段
3. 将提取到的 SkyWalking traceId 放入 MDC，key 为 `skyWalkingTraceId`

---

## 下游微服务层 - 链路ID的接收与继续传递

### 引入 SkyWalking 的相关依赖

> 文件路径：`damai-spring-cloud-framework/damai-service-component/pom.xml`

```xml
<dependency>
    <groupId>org.apache.skywalking</groupId>
    <artifactId>apm-toolkit-trace</artifactId>
    <version>${skywalking.apm-toolkit-trace.version}</version>
</dependency>
<dependency>
    <groupId>org.apache.skywalking</groupId>
    <artifactId>apm-toolkit-log4j-2.x</artifactId>
    <version>${skywalking.apm-toolkit-log4j-2.x.version}</version>
</dependency>
```

### BaseParameterFilter - 业务服务过滤器

> 文件路径：`damai-spring-cloud-framework/damai-service-component/src/main/java/com/damai/filter/BaseParameterFilter.java`

当请求从 Gateway 转发到下游微服务时，`BaseParameterFilter` 负责从请求 Header 中提取 `traceId` 等参数，并放入当前线程的 MDC 和 `BaseParameterHolder` 中。

```java
@Slf4j
public class BaseParameterFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(final HttpServletRequest request, 
            final HttpServletResponse response, final FilterChain filterChain) 
            throws ServletException, IOException {
        
        // 从 HTTP Header 中提取网关传递过来的参数
        String traceId = request.getHeader(TRACE_ID);
        String gray = request.getHeader(GRAY_PARAMETER);
        String userId = request.getHeader(USER_ID);
        String code = request.getHeader(CODE);
        
        try {
            // 将 traceId 放入 BaseParameterHolder 和 MDC
            if (StringUtil.isNotEmpty(traceId)) {
                BaseParameterHolder.setParameter(TRACE_ID, traceId);
                MDC.put(TRACE_ID, traceId);
            }
            if (StringUtil.isNotEmpty(gray)) {
                BaseParameterHolder.setParameter(GRAY_PARAMETER, gray);
                MDC.put(GRAY_PARAMETER, gray);
            }
            if (StringUtil.isNotEmpty(userId)) {
                BaseParameterHolder.setParameter(USER_ID, userId);
                MDC.put(USER_ID, userId);
            }
            if (StringUtil.isNotEmpty(code)) {
                BaseParameterHolder.setParameter(CODE, code);
                MDC.put(CODE, code);
            }
            filterChain.doFilter(request, response);
        } finally {
            // 请求结束后清理 ThreadLocal 和 MDC，防止内存泄漏
            BaseParameterHolder.removeParameter(TRACE_ID);
            MDC.remove(TRACE_ID);
            BaseParameterHolder.removeParameter(GRAY_PARAMETER);
            MDC.remove(GRAY_PARAMETER);
            BaseParameterHolder.removeParameter(USER_ID);
            MDC.remove(USER_ID);
            BaseParameterHolder.removeParameter(CODE);
            MDC.remove(CODE);
        }
    }
}
```

**关键要点**：
- 从 `request.getHeader(TRACE_ID)` 获取网关传递的 traceId
- 同时放入 `BaseParameterHolder`（ThreadLocal）和 `MDC`（日志上下文）
- 在 `finally` 中清理所有 ThreadLocal 和 MDC 数据，防止线程复用导致的内存泄漏

### SkyWalkingFilter - SkyWalking 原生链路ID获取

> 文件路径：`damai-spring-cloud-framework/damai-service-component/src/main/java/com/damai/filter/SkyWalkingFilter.java`

在下游微服务中，`SkyWalkingFilter` 通过 SkyWalking 的 `TraceContext.traceId()` API 获取当前请求的 SkyWalking 原生 traceId。

```java
public class SkyWalkingFilter extends OncePerRequestFilter {
    
    @Override
    protected void doFilterInternal(final HttpServletRequest request, 
            final HttpServletResponse response, final FilterChain filterChain) 
            throws ServletException, IOException {
        // 调用 SkyWalking API 获取原生 traceId
        String skyWalkingTraceId = TraceContext.traceId();
        
        try {
            if (StringUtil.isNotEmpty(skyWalkingTraceId)) {
                BaseParameterHolder.setParameter(SKY_WALKING_TRACE_ID, skyWalkingTraceId);
                MDC.put(SKY_WALKING_TRACE_ID, skyWalkingTraceId);
            }
            filterChain.doFilter(request, response);
        } finally {
            BaseParameterHolder.removeParameter(SKY_WALKING_TRACE_ID);
            MDC.remove(SKY_WALKING_TRACE_ID);
        }
    }
}
```

**关键说明**：
- `TraceContext.traceId()` 是 SkyWalking `apm-toolkit-trace` 提供的 API，可以获取 SkyWalking Agent 产生的原生 traceId
- 如果没有部署 SkyWalking Agent，该方法返回空字符串，不会影响系统运行
- 这样系统中同时拥有两个链路ID：自定义 `traceId` 和 SkyWalking 原生 `skyWalkingTraceId`

### FilterAutoConfiguration - 过滤器自动配置

> 文件路径：`damai-spring-cloud-framework/damai-service-component/src/main/java/com/damai/filter/FilterAutoConfiguration.java`

所有过滤器通过 Spring Boot 自动配置注册到容器中，并通过 `@Order` 注解控制执行顺序：

```java
public class FilterAutoConfiguration {
    
    @Bean
    @Order(1)
    public BaseParameterFilter baseParameterFilter(){
        return new BaseParameterFilter();
    }
    
    @Bean
    @Order(-1)
    public SkyWalkingFilter skyWalkingFilter(){
        return new SkyWalkingFilter();
    }
}
```

**执行顺序**（Order 值越小越先执行）：
1. `SkyWalkingFilter`（Order = -1）：先获取 SkyWalking 原生 traceId
2. `BaseParameterFilter`（Order = 1）：再从 Header 中获取自定义 traceId

自动配置注册文件：

> 文件路径：`damai-spring-cloud-framework/damai-service-component/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`

```
com.damai.feign.ExtraFeignAutoConfiguration
com.damai.filter.FilterAutoConfiguration
```

---

## Feign 调用 - 服务间链路ID传递

### FeignRequestInterceptor - Feign 请求拦截器

> 文件路径：`damai-spring-cloud-framework/damai-service-component/src/main/java/com/damai/feign/FeignRequestInterceptor.java`

当微服务 A 通过 Feign 调用微服务 B 时，`FeignRequestInterceptor` 负责将当前请求的 `traceId` 等参数传递到 Feign 请求的 Header 中，从而实现链路的跨服务传递。

```java
@Slf4j
@AllArgsConstructor
public class FeignRequestInterceptor implements RequestInterceptor {
    
    private final String serverGray;
    
    @Override
    public void apply(RequestTemplate template) {
        try {
            RequestAttributes ra = RequestContextHolder.getRequestAttributes();
            if (Objects.nonNull(ra)) {
                ServletRequestAttributes sra = (ServletRequestAttributes) ra;
                HttpServletRequest request = sra.getRequest();
                // 从当前请求 Header 中取出 traceId
                String traceId = request.getHeader(TRACE_ID);
                String code = request.getHeader(CODE);
                String gray = request.getHeader(GRAY_PARAMETER);
                if (StringUtil.isEmpty(gray)) {
                    gray = serverGray;
                }
                // 设置到 Feign 请求的 Header 中
                template.header(TRACE_ID, traceId);
                template.header(CODE, code);
                template.header(GRAY_PARAMETER, gray);
            }
        } catch (Exception e) {
            log.error("FeignRequestInterceptor apply error", e);
        }
    }
}
```

### ExtraFeignAutoConfiguration - Feign 拦截器自动配置

> 文件路径：`damai-spring-cloud-framework/damai-service-component/src/main/java/com/damai/feign/ExtraFeignAutoConfiguration.java`

```java
public class ExtraFeignAutoConfiguration {
    
    @Value(SERVER_GRAY)
    public String serverGray;
    
    @Bean
    public FeignRequestInterceptor feignRequestInterceptor(){
        return new FeignRequestInterceptor(serverGray);
    }
}
```

**传递链路**：`当前服务 Request Header` → `FeignRequestInterceptor` → `Feign Request Header` → `下游服务 BaseParameterFilter`

---

## 线程池 - 跨线程链路ID传递

### BaseThreadPool - 线程池基类

> 文件路径：`damai-thread-pool-framework/src/main/java/com/damai/base/BaseThreadPool.java`

在微服务中，经常会使用线程池来异步执行任务。由于 `ThreadLocal` 和 `MDC` 的数据在新线程中会丢失，`BaseThreadPool` 实现了跨线程的上下文传递。

```java
public class BaseThreadPool {
    
    // 获取父线程的 MDC 上下文
    protected static Map<String, String> getContextForTask() {
        return MDC.getCopyOfContextMap();
    }
   
    // 获取父线程的 BaseParameterHolder 上下文
    protected static Map<String, String> getContextForHold() {
        return BaseParameterHolder.getParameterMap();
    }
   
    // 包装 Runnable，实现上下文传递
    protected static Runnable wrapTask(final Runnable runnable, 
            final Map<String, String> parentMdcContext, 
            final Map<String, String> parentHoldContext) {
        return () -> {
            // 在子线程中设置父线程的上下文
            Map<String, Map<String, String>> preprocess = preprocess(parentMdcContext, parentHoldContext);
            Map<String, String> holdContext = preprocess.get("holdContext");
            Map<String, String> mdcContext = preprocess.get("mdcContext");
            try {
                runnable.run();
            } finally {
                // 任务完成后恢复子线程原来的上下文
                postProcess(mdcContext, holdContext);
            }
        };
    }
    
    private static Map<String, Map<String, String>> preprocess(
            final Map<String, String> parentMdcContext, 
            final Map<String, String> parentHoldContext) {
        Map<String, Map<String, String>> map = new HashMap<>(8);
        // 保存子线程当前的上下文（用于后续恢复）
        Map<String, String> holdContext = BaseParameterHolder.getParameterMap();
        Map<String, String> mdcContext = MDC.getCopyOfContextMap();
        // 将父线程的上下文设置到子线程中
        if (parentMdcContext == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(parentMdcContext);
        }
        if (parentHoldContext == null) {
            BaseParameterHolder.removeParameterMap();
        } else {
            BaseParameterHolder.setParameterMap(parentHoldContext);
        }
        map.put("holdContext", holdContext);
        map.put("mdcContext", mdcContext);
        return map;
    }
    
    private static void postProcess(Map<String, String> mdcContext, Map<String, String> holdContext) {
        // 恢复子线程原来的上下文
        if (mdcContext == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(mdcContext);
        }
        if (holdContext == null) {
            BaseParameterHolder.removeParameterMap();
        } else {
            BaseParameterHolder.setParameterMap(holdContext);
        }
    }
}
```

### BusinessThreadPool - 业务线程池

> 文件路径：`damai-thread-pool-framework/src/main/java/com/damai/BusinessThreadPool.java`

```java
public class BusinessThreadPool extends BaseThreadPool {
    private static ThreadPoolExecutor execute = null;

    static {
        execute = new ThreadPoolExecutor(
                Runtime.getRuntime().availableProcessors() + 1,
                maximumPoolSize(),
                60,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(600),
                new BusinessNameThreadFactory(),
                new ThreadPoolRejectedExecutionHandler.BusinessAbortPolicy());
    }
    
    public static void execute(Runnable r) {
        // wrapTask 包装任务，传递 MDC 和 BaseParameterHolder 上下文
        execute.execute(wrapTask(r, getContextForTask(), getContextForHold()));
    }

    public static <T> Future<T> submit(Callable<T> c) {
        return execute.submit(wrapTask(c, getContextForTask(), getContextForHold()));
    }
}
```

**跨线程传递的核心机制**：

1. **提交任务前**：通过 `getContextForTask()` 和 `getContextForHold()` 获取父线程的 MDC 和 BaseParameterHolder 上下文
2. **wrapTask 包装**：创建一个新的 Runnable/Callable，在执行前先将父线程的上下文设置到子线程中
3. **任务执行后**：在 `finally` 中恢复子线程原来的上下文，防止线程池复用时的上下文污染

### RequestParamContextFilter - 线程池模块的链路过滤器

> 文件路径：`damai-thread-pool-framework/src/main/java/com/damai/filter/RequestParamContextFilter.java`

```java
public class RequestParamContextFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, 
            FilterChain filterChain) throws ServletException, IOException {
        String traceId = request.getHeader(TRACE_ID);
        if (StringUtil.isNotEmpty(traceId)){
            MDC.put(TRACE_ID, traceId);
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(TRACE_ID);
        }
    }
}
```

---

## 日志输出 - 链路ID的最终呈现

### Log4j2 配置

> 文件路径（以 gateway-service 为例）：`damai-server/damai-gateway-service/src/main/resources/log4j2.xml`

在日志格式中通过 `%X{traceId}` 和 `%X{skyWalkingTraceId}` 输出链路ID：

```xml
<Properties>
    <Property name="PATTERN">
        [gateway-service] [%X{traceId}] [%X{skyWalkingTraceId}] %d{yyyy-MM-dd HH:mm:ss} %5p %c{1}:%L - %m%n
    </Property>
</Properties>
```

日志输出示例：

```
[gateway-service] [7182818284590451] [a]  2024-03-15 14:30:25  INFO RequestValidationFilter:128 - current thread readBody : reactor-http-nio-3
[user-service]    [7182818284590451] [b1c2d3e4f5a6.1.1] 2024-03-15 14:30:25  INFO UserService:45 - 查询用户信息
[order-service]   [7182818284590451] [b1c2d3e4f5a6.2.1] 2024-03-15 14:30:26  INFO OrderService:88 - 创建订单
```

可以看到，同一个请求的所有日志都携带了相同的 `traceId`（`7182818284590451`），通过搜索该 ID 即可串联整个请求链路。

### BaseJsonLayout - JSON 日志中的链路ID

> 文件路径：`damai-common/src/main/java/com/damai/log4j/BaseJsonLayout.java`

当日志需要以 JSON 格式发送到 ELK（Elasticsearch + Logstash + Kibana）时，`BaseJsonLayout` 会将 `traceId` 作为一个独立字段写入 JSON：

```java
abstract class BaseJsonLayout extends AbstractStringLayout {

    /**
     * 添加链路追踪信息
     */
    private void appendTraceInfo(Map<String, Object> logData) {
        String traceId = MDC.get(TRACE_ID);
        // 如果没有 traceId，给一个默认值，避免 ES 字段映射问题
        logData.put("traceId", StringUtil.isNotEmpty(traceId) ? traceId : "-");
    }
    
    /**
     * 构建增强后的日志数据
     */
    private Map<String, Object> buildEnhancedLogData(String rawJson) throws IOException {
        Map<String, Object> logData = new LinkedHashMap<>();
        logData.put("projectName", projectName);
        if (StringUtil.isNotEmpty(env)) {
            logData.put("env", env);
        }
        Map<String, Object> originalData = JSON_MAPPER.readValue(rawJson, LinkedHashMap.class);
        logData.putAll(originalData);
        // 添加链路追踪信息
        appendTraceInfo(logData);
        logData.put("localIp", resolveLocalIp());
        return logData;
    }
}
```

### DamaiJsonLayout - 自定义 Log4j2 插件

> 文件路径：`damai-common/src/main/java/com/damai/log4j/DamaiJsonLayout.java`

```java
@Plugin(name = "DamaiJsonLayout", category = Node.CATEGORY, 
        elementType = Layout.ELEMENT_TYPE, printObject = true)
public final class DamaiJsonLayout extends BaseJsonLayout {
    // ...
}
```

在 log4j2.xml 中通过以下方式使用：

```xml
<Socket name="Logstash" host="127.0.0.1" port="5047" protocol="TCP">
    <ThresholdFilter level="INFO"/>
    <DamaiJsonLayout projectName="${PROJECT_NAME}" env="${ENV}" charset="${ENCODING}" 
                     complete="false" compact="true" eventEol="true" 
                     locationInfo="true" includeStacktrace="true" />
</Socket>
```

---

## 消息队列 - 跨异步消息的链路追踪

### DelayOrderCancelMessageModule - 消息体中携带链路ID

> 文件路径：`damai-server-client/damai-customize-client/src/main/java/com/damai/module/DelayOrderCancelMessageModule.java`

在异步消息（如延迟队列）的场景中，由于消息的生产和消费不在同一个请求上下文中，系统通过在消息体中显式携带 `messageTraceId` 来实现消息级别的链路追踪：

```java
@Data
public class DelayOrderCancelMessageModule {
    
    private Long messageTraceId;  // 消息链路ID
    private Long messageId;       // 消息唯一ID
    private Long programId;       // 节目ID
    private Long orderNumber;     // 订单号
}
```

### DelayOrderCancelSend - 消息生产者

> 文件路径：`damai-server/damai-program-service/src/main/java/com/damai/service/delaysend/DelayOrderCancelSend.java`

```java
@Slf4j
@Component
public class DelayOrderCancelSend {
    
    @Autowired
    private UidGenerator uidGenerator;
    
    public void sendMessage(DelayOrderCancelDto delayOrderCancelDto){
        BusinessThreadPool.execute(() -> {
            // 生成消息链路ID和消息ID
            Long messageTraceId = uidGenerator.getUid();
            Long messageId = uidGenerator.getUid();
            
            DelayOrderCancelMessageModule module = new DelayOrderCancelMessageModule();
            module.setMessageTraceId(messageTraceId);
            module.setMessageId(messageId);
            module.setProgramId(delayOrderCancelDto.getProgramId());
            module.setOrderNumber(delayOrderCancelDto.getOrderNumber());
            
            // 记录消息发送日志（包含 messageTraceId）
            InsertMessageProducerRecordDto dto = new InsertMessageProducerRecordDto();
            dto.setMessageTraceId(messageTraceId);
            dto.setMessageId(messageId);
            // ... 发送消息
        });
    }
}
```

### DelayOrderCancelConsumer - 消息消费者

> 文件路径：`damai-server/damai-order-service/src/main/java/com/damai/service/delayconsumer/DelayOrderCancelConsumer.java`

```java
@Slf4j
@Component
public class DelayOrderCancelConsumer implements ConsumerTask {
    
    @Override
    public void execute(String content) {
        DelayOrderCancelMessageModule module = JSON.parseObject(content, DelayOrderCancelMessageModule.class);
        
        // 从消息体中取出链路ID
        Long messageTraceId = module.getMessageTraceId();
        Long messageId = module.getMessageId();
        
        // 记录消息消费日志（包含 messageTraceId，与生产者关联）
        InsertMessageConsumerRecordDto dto = new InsertMessageConsumerRecordDto();
        dto.setMessageId(messageId);
        dto.setMessageTraceId(messageTraceId);
        // ... 执行业务逻辑
    }
}
```

**消息链路追踪机制**：
1. 生产者使用 `UidGenerator` 生成 `messageTraceId`，写入消息体和消息发送记录表
2. 消费者从消息体中取出 `messageTraceId`，写入消息消费记录表
3. 通过 `messageTraceId` 可以将消息的生产和消费关联起来，实现跨异步消息的链路追踪

---

## 涉及的文件清单

| 模块 | 文件 | 作用 |
|------|------|------|
| **damai-common** | `Constant.java` | 定义 `TRACE_ID`、`SKY_WALKING_TRACE_ID` 等常量 |
| **damai-common** | `BaseParameterHolder.java` | ThreadLocal 线程绑定工具，存取链路参数 |
| **damai-common** | `BaseJsonLayout.java` | JSON 日志布局基类，输出 traceId 到 JSON |
| **damai-common** | `DamaiJsonLayout.java` | 自定义 Log4j2 插件，发送 JSON 日志到 ELK |
| **damai-gateway-service** | `RequestValidationFilter.java` | 网关全局过滤器，生成并传递 traceId |
| **damai-gateway-service** | `MdcSubscriber.java` | WebFlux 环境获取 SkyWalking traceId |
| **damai-service-component** | `BaseParameterFilter.java` | 下游服务过滤器，从 Header 提取 traceId |
| **damai-service-component** | `SkyWalkingFilter.java` | 获取 SkyWalking 原生 traceId |
| **damai-service-component** | `FilterAutoConfiguration.java` | 过滤器自动配置，注册 Bean 并控制顺序 |
| **damai-service-component** | `FeignRequestInterceptor.java` | Feign 拦截器，跨服务传递 traceId |
| **damai-service-component** | `ExtraFeignAutoConfiguration.java` | Feign 拦截器自动配置 |
| **damai-thread-pool-framework** | `BaseThreadPool.java` | 线程池基类，实现跨线程上下文传递 |
| **damai-thread-pool-framework** | `BusinessThreadPool.java` | 业务线程池，包装任务传递上下文 |
| **damai-thread-pool-framework** | `RequestParamContextFilter.java` | 线程池模块的链路过滤器 |
| **各服务** | `log4j2.xml` | 日志格式配置，包含 `%X{traceId}` |
| **damai-customize-client** | `DelayOrderCancelMessageModule.java` | 消息体，携带 messageTraceId |
| **damai-program-service** | `DelayOrderCancelSend.java` | 消息生产者，生成 messageTraceId |
| **damai-order-service** | `DelayOrderCancelConsumer.java` | 消息消费者，提取 messageTraceId |

---

## 断点调试指南

### 需要启动的服务

要调试完整的链路追踪流程，**最少**需要启动以下服务：

| 服务 | 端口 | 说明 |
|------|------|------|
| **Nacos** | 8848 | 注册中心（中间件，需提前启动） |
| **Redis** | 6379 | 缓存（中间件，需提前启动） |
| **damai-gateway-service** | 6085 | 网关服务（链路ID 的起点） |
| **damai-user-service** | — | 用户服务（接收链路ID 的下游服务） |

> 如果只想调试网关层的 traceId 生成，只启动 Gateway 即可。如果要看完整的链路传递，至少再启动一个下游服务（如 user-service）。

### 断点设置位置（按请求流转顺序）

#### 第一步：Gateway 生成 traceId

在 `RequestValidationFilter.java` 的 `doFilter` 方法中打断点：

```
文件：damai-server/damai-gateway-service/src/main/java/com/damai/filter/RequestValidationFilter.java
```

| 行号 | 代码 | 观察什么 |
|------|------|----------|
| **122** | `String traceId = request.getHeaders().getFirst(TRACE_ID);` | 查看请求头中是否已携带 traceId |
| **125-126** | `if (StringUtil.isEmpty(traceId)) { traceId = String.valueOf(uidGenerator.getUid()); }` | **核心断点**：观察 traceId 为空时，如何通过 UidGenerator 生成全局唯一 ID |
| **128** | `MDC.put(TRACE_ID, traceId);` | 观察 traceId 被放入 MDC |
| **130** | `headMap.put(TRACE_ID, traceId);` | 观察 traceId 被放入 Header Map，准备向下游传递 |
| **135** | `BaseParameterHolder.setParameter(TRACE_ID, traceId);` | 观察 traceId 被放入 ThreadLocal |

#### 第二步：Gateway 将 traceId 写入下游请求头

在 `decorateHead` 方法中打断点：

| 行号 | 代码 | 观察什么 |
|------|------|----------|
| **268-269** | `if (CollectionUtil.isNotEmpty(headMap)) { newHeaders.setAll(headMap); }` | **核心断点**：观察 traceId 如何被写入转发给下游服务的 HTTP Header |

#### 第三步：下游服务接收 traceId

在 `BaseParameterFilter.java` 中打断点：

```
文件：damai-spring-cloud-framework/damai-service-component/src/main/java/com/damai/filter/BaseParameterFilter.java
```

| 行号 | 代码 | 观察什么 |
|------|------|----------|
| **35** | `String traceId = request.getHeader(TRACE_ID);` | **核心断点**：观察从 Header 中取出的 traceId 是否和 Gateway 生成的一致 |
| **42-43** | `BaseParameterHolder.setParameter(TRACE_ID, traceId); MDC.put(TRACE_ID, traceId);` | 观察 traceId 被放入下游服务的 ThreadLocal 和 MDC |

#### 第四步：SkyWalking 原生 traceId 获取

在 `SkyWalkingFilter.java` 中打断点：

```
文件：damai-spring-cloud-framework/damai-service-component/src/main/java/com/damai/filter/SkyWalkingFilter.java
```

| 行号 | 代码 | 观察什么 |
|------|------|----------|
| **22** | `String skyWalkingTraceId = TraceContext.traceId();` | 观察 SkyWalking Agent 返回的原生 traceId（未部署 Agent 时返回空串） |

#### 第五步：Feign 跨服务传递

在 `FeignRequestInterceptor.java` 中打断点：

```
文件：damai-spring-cloud-framework/damai-service-component/src/main/java/com/damai/feign/FeignRequestInterceptor.java
```

| 行号 | 代码 | 观察什么 |
|------|------|----------|
| **39** | `String traceId = request.getHeader(TRACE_ID);` | 观察当前服务的 traceId |
| **45** | `template.header(TRACE_ID, traceId);` | **核心断点**：观察 traceId 如何被设置到 Feign 请求头中继续传递 |

#### 第六步：线程池跨线程传递

在 `BaseThreadPool.java` 中打断点：

```
文件：damai-thread-pool-framework/src/main/java/com/damai/base/BaseThreadPool.java
```

| 行号 | 代码 | 观察什么 |
|------|------|----------|
| **18** | `return MDC.getCopyOfContextMap();` | 观察父线程的 MDC 上下文（包含 traceId） |
| **58** | `MDC.setContextMap(parentMdcContext);` | **核心断点**：观察子线程如何接收父线程的 MDC 上下文 |

### 从前端触发请求（推荐场景）

本系统前端开发环境的 `VITE_SIGN_FLAG = 0`（不签名），请求头会自动带上 `no_verify: true`，网关层会**跳过签名验证**直接放行，这使得调试非常方便。

#### 场景一：打开首页（最简单，无需登录）

**操作**：启动前端后，直接打开首页

**请求链路**：`浏览器` → `前端 Vite 代理 (/barley-dev → 127.0.0.1:6085)` → `Gateway` → `program-service`

**触发的 API**：
- `POST /damai/program/program/category/selectByType` — 查询节目分类
- `POST /damai/program/program/home/list` — 查询首页节目列表

**命中断点**：`RequestValidationFilter.doFilter()` → `decorateHead()` → `BaseParameterFilter` → `SkyWalkingFilter`

#### 场景二：用户登录（体验完整 user-service 链路）

**操作**：在首页点击登录，输入账号密码

**请求链路**：`浏览器` → `Gateway` → `user-service`

**触发的 API**：
- `POST /damai/user/user/login`

**命中断点**：同场景一，但下游服务变成 user-service

#### 场景三：IDEA 内置 HTTP Client 发送请求（最推荐）

项目中已提供调试请求文件，直接在 IDEA 中打开即可使用：

```
文件：docs/trace-debug.http
```

在 IDEA 中打开该文件后，每个请求左侧会出现绿色 **▶** 按钮，点击即可发送请求，无需离开 IDE。

文件中包含的请求：

| # | 请求 | 用途 |
|---|------|------|
| 1 | `POST /damai/user/user/captcha/check/need` | 最简单的请求，无需登录 |
| 2 | `POST /damai/user/user/register` | 用户注册 |
| 3 | `POST /damai/user/user/login` | 用户登录 |
| 4 | `POST /damai/program/program/home/list` | 首页节目列表 |
| 5 | `POST /damai/program/program/category/selectByType` | 节目分类查询 |
| 6 | 手动指定 `traceId: my-custom-trace-12345` | 验证 Gateway 优先使用外部 traceId |
| 7 | 手动指定 `traceId` + `gray: true` | 验证灰度参数随链路传递 |
| 8 | 不带 `no_verify` 的请求 | 对比观察签名校验逻辑 |

> 关键：Header 中必须加 `no_verify: true`，否则网关会进行签名校验。

#### 场景四：手动指定 traceId

使用 `trace-debug.http` 中的第 6 个请求，Header 中带了 `traceId: my-custom-trace-12345`，在断点处观察 `traceId` 变量的值是否为 `my-custom-trace-12345`，验证 Gateway 优先使用外部传入的 traceId 而非自动生成。

### 推荐断点调试步骤（快速上手）

```
Step 1  启动中间件：Nacos(8848) + Redis(6379)
Step 2  IDEA 中以 Debug 模式启动 damai-gateway-service
Step 3  IDEA 中以 Debug 模式启动 damai-user-service（或 damai-program-service）
Step 4  在 RequestValidationFilter.java 第 125 行打断点
Step 5  在 BaseParameterFilter.java 第 35 行打断点
Step 6  在 IDEA 中打开 docs/trace-debug.http
Step 7  点击第 1 个请求（captcha/check/need）左侧的 ▶ 按钮发送
Step 8  程序会先停在 Gateway 的断点 → 观察 traceId 生成过程 → 按 F9 继续
Step 9  程序停在 user-service 的断点 → 观察 traceId 是否和 Gateway 一致
Step 10 查看控制台日志，确认日志中 [traceId] 部分打印了相同的 ID
```

### IDEA 调试技巧

1. **条件断点**：右键断点 → 添加条件 `"traceId".equals(TRACE_ID)` 避免无关请求触发
2. **Evaluate Expression**：在断点处按 `Alt+F8`，输入 `MDC.get("traceId")` 查看当前 MDC 中的值
3. **日志断点**：右键断点 → 取消勾选 Suspend → 勾选 Log → 输入 `">>> traceId=" + traceId`，不停顿只打印日志
4. **多服务调试**：IDEA 支持同时 Debug 多个服务，在 Services 面板中可以看到所有服务的断点命中情况

---

## 总结

本系统的自定义分布式链路追踪实现了**双链路ID**机制：

1. **自定义 traceId**：在 Gateway 网关层通过 `UidGenerator` 生成全局唯一 ID，通过 HTTP Header 在服务间传递
2. **SkyWalking traceId**：通过 SkyWalking Agent 自动注入，在 WebFlux 环境通过 `MdcSubscriber` 从 Reactor Context 中提取，在 Servlet 环境通过 `SkyWalkingFilter` + `TraceContext.traceId()` 获取

链路ID的传递覆盖了以下场景：

| 场景 | 实现方式 |
|------|----------|
| **Gateway → 下游服务** | HTTP Header 传递 |
| **服务 → 服务（Feign）** | `FeignRequestInterceptor` 拦截器 |
| **主线程 → 子线程** | `BaseThreadPool.wrapTask()` 包装任务 |
| **消息生产 → 消息消费** | 消息体中携带 `messageTraceId` |
| **日志输出** | MDC + `%X{traceId}` 格式化 / JSON 日志中的 traceId 字段 |
