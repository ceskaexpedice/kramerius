# Export status page template

The status page is rendered from Markdown and wrapped in the built-in responsive layout and CSS. The default template is `user-request-status.md` in this directory.

To override it, set `userrequests.status.template` in the Kramerius configuration to a Markdown file. Without that setting, the application checks `$HOME/.kramerius4/templates/user-request-status.md`. A language-specific template next to the selected file takes precedence, for example `user-request-status.de.md` for `Accept-Language: de`.

The template may use Markdown and inline HTML. These placeholders insert the page's built-in components:

* `{{brand}}` — Kramerius heading and source-library logo/name.
* `{{page_title}}` — localized page heading.
* `{{status}}` — live process status.
* `{{metadata}}` — title, author, publisher, publication place, and year. The title links to the item's `/uuid/{pid}` page when a client URL is configured.
* `{{download}}` — shown only when the export succeeded and the file is available.

Keep the placeholders for components that should appear. Their inner HTML has IDs used by the status page's polling script.

When a completed export is available, the download action starts the configured Keycloak login and automatically downloads the file after successful login. Keycloak must allow the status page URL as a redirect URI for the client configured in `keycloak.json`.

Translations are UTF-8 Java properties files named after the template, such as `user-request-status-de.properties`. The built-in Czech and English files show all supported keys. For another language, add a properties file with the same keys; missing translations fall back to Czech. Language names come from `Accept-Language`. The `status.fileMissing` message is used if a completed export's file has been removed; successful exports are rechecked every 30 seconds so the download link disappears when the file is no longer available.
