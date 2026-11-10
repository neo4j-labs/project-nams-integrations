package nams_test

import "strings"

// e2eSettings is what the e2e suite reads from the environment. There is no
// default endpoint, so a run never sends e2e traffic to production by
// accident. CI sets MEMORY_ENDPOINT to the NAMS dev API and
// MEMORY_E2E_USER_ID to a prefix unique to the run.
type e2eSettings struct {
	Endpoint     string
	APIKey       string
	UserIDPrefix string
}

// readE2ESettings returns the settings, or a non-empty skip reason that names
// each of MEMORY_API_KEY and MEMORY_ENDPOINT that is missing.
func readE2ESettings(getenv func(string) string) (e2eSettings, string) {
	settings := e2eSettings{
		Endpoint:     strings.TrimSpace(getenv("MEMORY_ENDPOINT")),
		APIKey:       strings.TrimSpace(getenv("MEMORY_API_KEY")),
		UserIDPrefix: strings.TrimSpace(getenv("MEMORY_E2E_USER_ID")),
	}
	var missing []string
	if settings.APIKey == "" {
		missing = append(missing, "MEMORY_API_KEY")
	}
	if settings.Endpoint == "" {
		missing = append(missing, "MEMORY_ENDPOINT")
	}
	if len(missing) > 0 {
		verb := " is not set"
		if len(missing) > 1 {
			verb = " are not set"
		}
		return e2eSettings{}, strings.Join(missing, " and ") + verb
	}
	if settings.UserIDPrefix == "" {
		settings.UserIDPrefix = "tck-e2e-go"
	}
	return settings, ""
}
