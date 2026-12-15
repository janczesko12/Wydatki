# Prywatny kanał TEST – Wydatki

Kanał TEST buduje osobny APK z nazwą wersji \`TEST-<numer>\`. Nie publikuje APK na publicznym GitHub Releases. Plik APK oraz metadane aktualizacji trafiają do Firebase Storage.

## Jak uruchamia się build TEST

- Push do gałęzi \`test\`, \`test/**\` lub \`feature/**\` uruchamia prywatny build TEST.
- Ręczne uruchomienie workflow \`Android Release\` pozwala wybrać \`test\` albo \`public\`.
- Tag \`v*\` buduje publiczną wersję i publikuje ją w GitHub Releases.
- Build TEST używa tego samego applicationId i podpisu co publiczna aplikacja, żeby Android mógł zainstalować go jako aktualizację.

## Wymagane sekrety GitHub

W repozytorium: Settings → Secrets and variables → Actions:

- \`GOOGLE_SERVICES_JSON\` – zawartość pliku \`google-services.json\` zakodowana Base64 (tak jak w dotychczasowym workflow).
- \`FIREBASE_SERVICE_ACCOUNT_JSON\` – JSON konta usługi Google Cloud/Firebase, które ma uprawnienie do zapisu obiektów w Storage (np. Storage Object Admin).
- \`SIGNING_KEY\` – Base64 pliku keystore Android.
- \`ALIAS\` – alias klucza.
- \`KEY_STORE_PASSWORD\` – hasło keystore.
- \`KEY_PASSWORD\` – hasło klucza.

Włącz Firebase Authentication → Email/Password oraz utwórz bazę Firestore i Firebase Storage.

## Reguły Firebase

1. Opublikuj zawartość pliku \`firestore.rules\` w Firebase Console → Firestore Database → Rules.
2. Opublikuj zawartość pliku \`firebase/storage.rules\` w Firebase Console → Storage → Rules.
3. Upewnij się, że Firebase Storage ma aktywny bucket. Workflow pobiera jego nazwę z \`app/google-services.json\`.

Reguły Storage pozwalają pobierać pliki z \`beta/releases/\` wyłącznie zalogowanym kontom z aktywnym dokumentem \`betaTesters/{uid}\`. Zapis do Storage jest zablokowany dla aplikacji klienckiej.

## Dodawanie testerów

1. Tester instaluje APK TEST i wybiera „UTWÓRZ KONTO TESTERA” albo loguje się istniejącym kontem Firebase.
2. W Firebase Console → Authentication skopiuj UID jego konta.
3. W Firestore utwórz kolekcję \`betaTesters\` i dokument, którego ID jest dokładnie tym UID.
4. Dodaj pole \`active\` typu Boolean o wartości \`true\`.

Przykładowy dokument:

\`\`\`json
{
  "active": true
}
\`\`\`

Aby odebrać dostęp, ustaw \`active: false\` albo usuń dokument. Aplikacja nasłuchuje zmian uprawnień i blokuje dostęp do kanału TEST po ich cofnięciu.

## Publikowanie aktualizacji TEST

Po pushu do gałęzi testowej GitHub Actions:
1. buduje i podpisuje APK,
2. tworzy \`beta/releases/latest.json\` z numerem builda,
3. nadpisuje w Firebase Storage:
   - \`beta/releases/latest.apk\`
   - \`beta/releases/latest.json\`

Testerzy sprawdzają nową wersję automatycznie po wejściu do aplikacji lub ręcznie w Ustawieniach → Kanał TEST. Przed aktualizacją aplikacja wykonuje kopię JSON lokalnie i kopię Firestore, jeśli konto jest połączone.

## Ważne

Kanał TEST wymaga wdrożenia obu zestawów reguł oraz sekretu \`FIREBASE_SERVICE_ACCOUNT_JSON\`. Jeśli go nie ma lub konto usługi nie ma dostępu do bucketu, workflow nie opublikuje aktualizacji prywatnej.
