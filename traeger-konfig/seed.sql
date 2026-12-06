-- Karte 1610: Testbenutzer fuer ./traeger (nur lokal, Wegwerf-Datenbank). Offensichtliche Testwerte:
-- Passwort jeweils «traeger» (bcrypt, Kosten 12). Nie auf einer echten Instanz verwenden.
-- Rollen wie PlaintextInitLoader (XStream-Set), Mandat «default» als Rolle PROPERTY_MANDAT_DEFAULT.
INSERT INTO my_user_entity (username, password, roles, must_change_password, vorname, nachname)
SELECT u.name, '$2a$12$0On0lQ1j7wYmb1wyXhxqpeEd408ls5QnSimk2n8gUswxruAwZsarm', u.roles, false, 'Test', u.nachname
FROM (VALUES
    ('root@traeger.test', '<set><string>root</string><string>admin</string><string>user</string><string>PROPERTY_MANDAT_DEFAULT</string></set>', 'Root'),
    ('benutzer@traeger.test', '<set><string>user</string><string>PROPERTY_MANDAT_DEFAULT</string></set>', 'Benutzer')
) AS u(name, roles, nachname)
WHERE NOT EXISTS (SELECT 1 FROM my_user_entity m WHERE m.username = u.name);
