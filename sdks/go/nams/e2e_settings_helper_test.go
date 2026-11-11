package nams_test

import "strings"

type e2eSettings struct {
	Endpoint string
	APIKey   string
}

func readE2ESettings(getenv func(string) string) (e2eSettings, string) {
	settings := e2eSettings{
		Endpoint: strings.TrimSpace(getenv("MEMORY_ENDPOINT")),
		APIKey:   strings.TrimSpace(getenv("MEMORY_API_KEY")),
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
	return settings, ""
}
