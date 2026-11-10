package nams_test

import "testing"

const e2eTestDevEndpoint = "https://nams.development.example.test/v1"

func envOf(values map[string]string) func(string) string {
	return func(name string) string { return values[name] }
}

func TestReadE2ESettingsFromEnvironment(t *testing.T) {
	got, skip := readE2ESettings(envOf(map[string]string{
		"MEMORY_ENDPOINT":    " " + e2eTestDevEndpoint + " ",
		"MEMORY_API_KEY":     " key ",
		"MEMORY_E2E_USER_ID": "e2e-7-1-go",
	}))
	want := e2eSettings{Endpoint: e2eTestDevEndpoint, APIKey: "key", UserIDPrefix: "e2e-7-1-go"}
	if skip != "" || got != want {
		t.Fatalf("got %+v, skip %q; want %+v", got, skip, want)
	}
}

func TestReadE2ESettingsDefaultsTheUserPrefix(t *testing.T) {
	got, _ := readE2ESettings(envOf(map[string]string{
		"MEMORY_ENDPOINT": e2eTestDevEndpoint,
		"MEMORY_API_KEY":  "key",
	}))
	if got.UserIDPrefix != "tck-e2e-go" {
		t.Errorf("UserIDPrefix = %q, want tck-e2e-go", got.UserIDPrefix)
	}
}

func TestReadE2ESettingsSkipReasons(t *testing.T) {
	for _, tc := range []struct {
		name string
		env  map[string]string
		want string
	}{
		{"no endpoint, so no production fallback", map[string]string{"MEMORY_API_KEY": "key"}, "MEMORY_ENDPOINT is not set"},
		{"blank key", map[string]string{"MEMORY_ENDPOINT": e2eTestDevEndpoint, "MEMORY_API_KEY": " "}, "MEMORY_API_KEY is not set"},
		{"neither", map[string]string{}, "MEMORY_API_KEY and MEMORY_ENDPOINT are not set"},
	} {
		t.Run(tc.name, func(t *testing.T) {
			if _, skip := readE2ESettings(envOf(tc.env)); skip != tc.want {
				t.Errorf("skip = %q, want %q", skip, tc.want)
			}
		})
	}
}
