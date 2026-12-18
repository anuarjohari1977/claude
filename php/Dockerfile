ARG PHP_VERSION=8.3
FROM php:${PHP_VERSION}-apache

# Sambungan PHP yang biasa digunakan di production
RUN apt-get update && apt-get install -y --no-install-recommends \
        libpq-dev libzip-dev libpng-dev libjpeg-dev libfreetype6-dev libicu-dev libonig-dev apache2-utils \
    && docker-php-ext-configure gd --with-freetype --with-jpeg \
    && docker-php-ext-install -j"$(nproc)" mysqli pdo_mysql pgsql pdo_pgsql gd zip intl mbstring opcache \
    && a2enmod rewrite headers \
    && rm -rf /var/lib/apt/lists/*

COPY --from=composer:2 /usr/bin/composer /usr/bin/composer
COPY php.ini /usr/local/etc/php/conf.d/zz-testlab.ini
COPY testlab.conf /etc/apache2/conf-enabled/testlab.conf
COPY runner-vhost.conf /etc/apache2/sites-enabled/010-runner.conf
COPY runner/ /opt/testlab-runner/
COPY entrypoint.sh /usr/local/bin/testlab-entrypoint
RUN chmod +x /usr/local/bin/testlab-entrypoint

ENTRYPOINT ["testlab-entrypoint"]
CMD ["apache2-foreground"]
