package nams_test

import (
	"testing"

	"github.com/stretchr/testify/assert"
)

const e2eTestDevEndpoint = "https://nams.development.example.test/v1"

func TestReadE2ESettings(t *testing.T) {
	cases := map[string]struct {
		env  map[string]string
		want e2eSettings
		skip string
	}{
		"both set, trimmed": {
			env:  map[string]string{"MEMORY_ENDPOINT": " " + e2eTestDevEndpoint + " ", "MEMORY_API_KEY": " key "},
			want: e2eSettings{Endpoint: e2eTestDevEndpoint, APIKey: "key"},
		},
		"no endpoint, so no production fallback": {
			env:  map[string]string{"MEMORY_API_KEY": "key"},
			skip: "MEMORY_ENDPOINT is not set",
		},
		"blank key": {
			env:  map[string]string{"MEMORY_ENDPOINT": e2eTestDevEndpoint, "MEMORY_API_KEY": " "},
			skip: "MEMORY_API_KEY is not set",
		},
		"neither": {
			env:  map[string]string{},
			skip: "MEMORY_API_KEY and MEMORY_ENDPOINT are not set",
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			got, skip := readE2ESettings(func(name string) string { return tc.env[name] })

			assert.Equal(t, tc.want, got)
			assert.Equal(t, tc.skip, skip)
		})
	}
}
