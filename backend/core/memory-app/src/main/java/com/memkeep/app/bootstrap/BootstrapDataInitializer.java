package com.memkeep.app.bootstrap;

import com.memkeep.auth.apikey.ApiKeyService;
import com.memkeep.auth.config.AppProperties;
import com.memkeep.domain.Tenant;
import com.memkeep.domain.User;
import com.memkeep.domain.repository.ApiKeyRepository;
import com.memkeep.domain.repository.TenantRepository;
import com.memkeep.domain.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 首次启动初始化：默认租户 + 管理员账号 + 服务面 API Key。
 * 凭据来源 app.security.*（可用环境变量覆盖），生产环境必须立即修改。
 */
@Component
public class BootstrapDataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapDataInitializer.class);

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final ApiKeyRepository apiKeyRepository;
    private final ApiKeyService apiKeyService;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties props;

    public BootstrapDataInitializer(TenantRepository tenantRepository,
                                    UserRepository userRepository,
                                    ApiKeyRepository apiKeyRepository,
                                    ApiKeyService apiKeyService,
                                    PasswordEncoder passwordEncoder,
                                    AppProperties props) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.apiKeyRepository = apiKeyRepository;
        this.apiKeyService = apiKeyService;
        this.passwordEncoder = passwordEncoder;
        this.props = props;
    }

    @Override
    public void run(String... args) {
        var security = props.getSecurity();

        Tenant tenant = tenantRepository.findByName("default")
                .orElseGet(() -> tenantRepository.save(Tenant.of("default")));

        if (userRepository.findByUsername(security.getAdminUsername()).isEmpty()) {
            User admin = new User();
            admin.setTenantId(tenant.getId());
            admin.setUsername(security.getAdminUsername());
            admin.setPasswordHash(passwordEncoder.encode(security.getAdminPassword()));
            admin.setRole("ADMIN");
            userRepository.save(admin);
            log.warn("已创建默认管理员账号 {}，生产环境请立即修改密码", security.getAdminUsername());
        }

        if (apiKeyService.verify(security.getServiceApiKey()).isEmpty()) {
            apiKeyService.create(tenant.getId(), "default", security.getServiceApiKey());
            log.warn("已创建默认服务面 API Key（请求头 X-API-Key），仅限开发环境使用");
        }
    }
}
