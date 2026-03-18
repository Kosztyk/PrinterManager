
FROM eclipse-temurin:25-jdk-alpine-3.22 AS builder
WORKDIR /src
COPY gradlew /src/gradlew
COPY gradle /src/gradle
COPY build.gradle.kts settings.gradle.kts gradle.properties /src/
COPY src /src/src
RUN chmod +x /src/gradlew && /src/gradlew buildFatJar --no-daemon

FROM eclipse-temurin:25.0.2_10-jre-alpine-3.22
RUN apk add --no-cache         avahi avahi-tools cups cups-filters brlaser epson-inkjet-printer-escpr         dbus ipptool tini libreoffice python3 py3-pip py3-virtualenv     && mkdir -p /var/run/cups /var/spool/cups /var/log/cups /app /app/config /app/data /app/email2print
WORKDIR /app
COPY --from=builder /src/build/libs/*-all.jar /app/server.jar
COPY docker/conf/cupsd.conf /etc/cups/cupsd.conf
COPY docker/conf/cups-browsed.conf /etc/cups/cups-browsed.conf
COPY docker/conf/avahi-daemon.conf /etc/avahi/avahi-daemon.conf
COPY docker/entrypoint.sh /app/entrypoint.sh
COPY email2print /app/email2print
COPY db /app/db
RUN chmod +x /app/entrypoint.sh     && python3 -m venv /opt/email2print-venv     && /opt/email2print-venv/bin/pip install --no-cache-dir -r /app/email2print/requirements.txt
EXPOSE 8097
EXPOSE 631
ENTRYPOINT ["/sbin/tini", "--", "/app/entrypoint.sh"]
