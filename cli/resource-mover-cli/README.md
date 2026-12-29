# Resource Mover CLI

This is a command line interface that will move resources from one module to another.

## Usage

You can run the script with the following command:

```bash
./scripts/resource-mover --from <source-module-path> --to <target-module-path> --keys <keys-to-move>
```

The **source-module-path** should be the path to the module that contains the resources you want to move.

The **target-module-path** should be the path to the module where you want to move the resources.

The **keys-to-move** should be the keys of the resources you want to move. You can pass multiple keys separated by a comma.

## Normalizing Compose resources

Compose Multiplatform resources do not understand parts of the Android string format. Moving keys into a
`composeResources` directory normalizes them automatically. To normalize files that were copied or merged
from upstream (for example after a Weblate sync), run:

```bash
./scripts/resource-mover --normalize .
```

This removes `<xliff:g>` wrappers, unescapes `\'` and `\"`, and turns `%s` / `%d` into `%1$s` / `%1$d`, which is
what `stringResource(id, args)` substitutes. Add `--dry-run` to only list the files that need it.
