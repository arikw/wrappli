# Contributing

Thank you for helping. Issues and pull requests are welcome.

## Before your first pull request: the contributor agreement

Wrappli is dual-licensed (GPL-3.0-or-later for everyone, and a commercial license on request; see
[`LICENSING.md`](LICENSING.md)). Dual licensing is only possible when one owner holds the copyright
to all of the code. So contributions are accepted on this condition, which you confirm by adding
the line below to your pull request description:

> I have the right to submit this contribution, and I assign its copyright to the Wrappli
> copyright holder (Arik W., https://wzmn.net), who may license it under the GPL-3.0-or-later and under other licenses,
> including commercial ones. The contribution will always remain available under the
> GPL-3.0-or-later.

*This is a plain-language agreement, not legal advice. If you need a formal Contributor License
Agreement for your employer, open an issue first.*

## Practical notes

- Build and test inside the container: `scripts/gradle test assembleDebug`.
- [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md) describes how the project is put together.
- No Google Play Services, analytics or telemetry, and no network requests the user did not ask for.
- Keep the shell template small: every app Wrappli creates carries it.
