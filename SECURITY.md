# Política de seguridad

## Reportar una vulnerabilidad

Si encuentras un fallo de seguridad (cripto, protocolo, fuga de datos,
comportamiento inesperado del borrado), **NO abras un Issue público**.

1. Usa "Report a vulnerability" de GitHub (pestaña *Security* → *Advisories*)
   o contacta con los mantenedores por el medio que indiquen en el perfil.
2. Incluye: versión, dispositivo, pasos de reproducción y el log de
   diagnóstico si aplica.

Respuesta objetivo: acknowledgment en 72 h, evaluación en 7 días, fix para
problemas confirmados lo antes posible y crédito en el changelog si lo deseas.

## Alcance

- App Android (`app/`), protocolos (NearWipe y NeRD), herramientas (`tools/`).
- Fuera de alcance: los protocolos de Apple/Google en sí, vulnerabilidades que
  requieran hardware físico en posesión del atacante, o uso contra dispositivos
  de terceros (eso es abuso, no una vulnerabilidad).

## Principios del proyecto

- Cero secretos embebidos; la seguridad vive en el handshake + PIN.
- Ninguna comunicación con servidores (sin telemetría, sin licencias).
- El borrado exige sesión segura, auditoría del dispositivo y doble
  confirmación del usuario.
