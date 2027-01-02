package com.ragkb.config;

import java.util.Map;

import javax.sql.DataSource;

import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.annotation.MapperScan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;

/**
 * MyBatis-Plus configuration for the MySQL metadata store (rag_meta) only.
 *
 * <p>The project has two datasources (MySQL + PostgreSQL, see DataSourceConfig). Only the
 * MySQL-side single-table repositories are migrated to MyBatis-Plus in this slice; the
 * PostgreSQL repositories (pgvector search, chunk deletion) and the multi-table/aggregate
 * repositories keep using JdbcTemplate. Therefore exactly one SqlSessionFactory is registered
 * here, bound to {@code mysqlDataSource}, with its own {@link MybatisPlusInterceptor} carrying
 * {@link PaginationInnerInterceptor} for {@link DbType#MYSQL}.
 *
 * <p>The pagination interceptor is a MyBatis plugin attached to a specific SqlSessionFactory
 * (via {@code setPlugins}); it is not global. If PostgreSQL mappers are added later, create a
 * separate SqlSessionFactory for {@code postgresDataSource} with its own interceptor configured
 * with {@code DbType.POSTGRE_SQL} and a distinct @MapperScan package / sqlSessionFactoryRef.
 *
 * <p>No XML mapper files are used: mappers live in {@code com.ragkb.mapper} and use annotations
 * or BaseMapper/Wrapper. Spring transactions (mysqlTransactionManager / mysqlTransactionTemplate
 * in DataSourceConfig) remain unchanged; MyBatis-Spring joins the active Spring transaction.
 */
@Configuration
// Only sqlSessionTemplateRef is specified: MyBatis-Spring warns when both factory and template
// refs are given ("Cannot use both: sqlSessionTemplate and sqlSessionFactory together"), and the
// template already wraps mysqlSqlSessionFactory.
@MapperScan(basePackages = "com.ragkb.mapper",
        sqlSessionTemplateRef = "mysqlSqlSessionTemplate")
public class MybatisPlusConfig {

    private static final Logger log = LoggerFactory.getLogger(MybatisPlusConfig.class);

    @Bean
    public MybatisPlusInterceptor mysqlMybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    @Bean
    @Primary
    public SqlSessionFactory mysqlSqlSessionFactory(
            @Qualifier("mysqlDataSource") DataSource mysqlDataSource,
            @Qualifier("mysqlMybatisPlusInterceptor") MybatisPlusInterceptor interceptor) throws Exception {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(mysqlDataSource);
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        factory.setConfiguration(configuration);
        factory.setPlugins(interceptor);
        return factory.getObject();
    }

    @Bean
    @Primary
    public SqlSessionTemplate mysqlSqlSessionTemplate(
            @Qualifier("mysqlSqlSessionFactory") SqlSessionFactory sqlSessionFactory) {
        return new SqlSessionTemplate(sqlSessionFactory);
    }

    /**
     * Startup self-check: logs the SqlSessionFactory/SqlSessionTemplate bean names and the
     * DataSource each factory actually uses, so misconfiguration (duplicate auto-configured
     * factory or wrong datasource) is visible in the startup log.
     */
    @Bean
    public ApplicationRunner mybatisPlusStartupCheck(ApplicationContext context,
                                                     @Qualifier("mysqlDataSource") DataSource mysqlDataSource) {
        return args -> {
            Map<String, SqlSessionFactory> factories = context.getBeansOfType(SqlSessionFactory.class);
            Map<String, SqlSessionTemplate> templates = context.getBeansOfType(SqlSessionTemplate.class);
            log.info("MyBatis-Plus startup check: SqlSessionFactory beans={} (count={}), SqlSessionTemplate beans={} (count={})",
                    factories.keySet(), factories.size(), templates.keySet(), templates.size());
            factories.forEach((name, factory) -> {
                DataSource used = factory.getConfiguration().getEnvironment().getDataSource();
                log.info("MyBatis-Plus SqlSessionFactory '{}' uses DataSource bean '{}' (isMysqlDataSource={}, dbType=MYSQL)",
                        name, describeDataSource(context, used), used == mysqlDataSource);
            });
        };
    }

    private static String describeDataSource(ApplicationContext context, DataSource dataSource) {
        for (String name : context.getBeanNamesForType(DataSource.class)) {
            if (context.getBean(name) == dataSource) {
                return name;
            }
        }
        return "<unknown>";
    }
}
