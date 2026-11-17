---
name: go-guidelines
description: The Dev Surface team's Go rules, mined from their review comments. Use when writing or reviewing Go code.
---

# Go guidelines

Leave anything `gofmt` or `golangci-lint` catches to CI.

Where these rules are silent, follow the [Google Go Style Guide](https://google.github.io/styleguide/go/guide)
and its [decisions](https://google.github.io/styleguide/go/decisions). Where they conflict, these rules win.

## Tests

- **Table-driven tests.** Write related cases as one table-driven test (a map or slice of cases run with `t.Run`),
  not one `TestX` function per case. Add a new case to the existing table. Use testify `assert`/`require` and shared
  setup helpers so each case shows only what differs.
- Assert the specific error (`require.ErrorIs`, `assert.EqualError`), not just `assert.Error`.
- Use `assert.Eventually` or a channel instead of `time.Sleep`. Use `t.Cleanup` or `defer` for teardown. Use
  `require` or `t.Fatal` in tests, never `panic`.
- Put test-only helpers in `_test.go` files.

## Errors

- Wrap with context: `fmt.Errorf("doing x: %w", err)`. Use `errors.New` when nothing is formatted.
- `_ = f()` and `x, _ :=` on a fallible call need a stated reason. For constant inputs use `Must*`
  (`regexp.MustCompile`).
- Call `log.Fatal` only in `main`. Elsewhere it skips deferred cleanup and leaves the caller no way to handle the
  error. Library and plugin code returns errors instead of panicking.
- Use comma-ok type assertions (`v, ok := x.(T)`) and check `ok`. Nil-check optional pointers before dereferencing.
- Use `IsNotFound` from `k8s.io/apimachinery/pkg/api/errors` to treat a missing resource as a valid state.

## Types and signatures

- Constructors return concrete types, not interfaces. Define the interface at the consumer, when a second
  implementation exists.
- Prefer a concrete type or generics over `any`.
- Prefer returning values over mutating pointer parameters.
- Model values with precise types: `bool`, not `"true"`; a pointer when unset must differ from the zero value.

## Idiomatic style

- Use camelCase identifiers (`appName`, not `APP_NAME`). Avoid stutter with the package name
  (`containerrunner.GetDriver`, not `GetContainerRunnerDriver`).
- Export only what other packages use.
- Make it a plain function when the receiver is unused.
- Prefer `:=` over `var x T = ...` inside functions. Group same-type parameters.
- Use an unexported custom type for context keys.
- Use `filepath.Join` for paths, `url.PathEscape` for values in URL paths, and stdlib helpers (`strings.Join`,
  `slices.Clone`) over hand-rolled loops.
- Skip redundant zero values (`Foo{Bar: ""}`).
- Pre-allocate a slice you fill in a loop when the length is known: `make([]T, 0, len(items))`.

## Concurrency and context

- Pass the request `ctx` to outbound calls, not `context.Background()`.
- Guard state shared across goroutines (`sync`, `atomic`, channels). Run tests with `-race`.
- Clone package-level slices before handing them out.

## Kubernetes reconcilers

- Compute actual state, then desired state in `getDesiredState`, then reconcile the diff. Delete what exists but is
  not desired.
- Return `reconciled=false` after any change. Update conditions only when they differ.
- Use `OwnerReferences` for cleanup and label selectors for filtering.
- Run the codegen target after changing CRD or API types, and commit the output.

## CLI commands (cobra)

- Mark required flags `(required)` in the help text. Reuse the shared flag names and shorthands.
- Write help text for the user ("Returns databases for..."), not "This endpoint...".
