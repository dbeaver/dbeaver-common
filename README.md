# DBeaver Common
[![CI](https://github.com/dbeaver/dbeaver-common/actions/workflows/push-pr-devel.yml/badge.svg)](https://github.com/dbeaver/dbeaver-common/actions/workflows/push-pr-devel.yml)
[![Apache 2.0](https://img.shields.io/github/license/cronn-de/jira-sync.svg)](http://www.apache.org/licenses/LICENSE-2.0)

Common utils and dependencies for all [DBeaver](https://github.com/dbeaver) projects

This repository is a requirement for the following products:
- [DBeaver Community](https://github.com/dbeaver/dbeaver)
- [CloudBeaver Community](https://github.com/dbeaver/cloudbeaver)

It must be checked out in the same directory where the main repository is located.

What is inside:
- root: root Maven module for all projects. Defines base properties and dependencies (such as Tycho)
- modules: base Java utilities

## Using local P2 dependencies

The `local-p2` Maven profile, defined in `root/pom.xml` and inherited by product builds,
uses locally built DBeaver dependencies instead of the published dependency repository.

Before enabling the profile:

1. Set the `DBEAVER_DEV_HOME` environment variable to the absolute path of the directory containing
   your DBeaver repository checkouts. The variable must be set and nonblank; Maven Enforcer checks it
   during the `validate` phase.
2. Build the dependency repositories required by your product. The profile consumes existing P2
   build outputs; it does not build them automatically.

For Community builds, the profile sets `repo.p2.dbeaver-ce.url` to
`file:${env.DBEAVER_DEV_HOME}/dbeaver-deps-ce/p2/repository/target/repository/`.

Enable it explicitly with `-Plocal-p2`, alongside any product profiles. For example, from the
`dbeaver` checkout:

```sh
export DBEAVER_DEV_HOME=/path/to/development
../dbeaver-common/mvnw -f product/aggregate/pom.xml \
  -Plocal-p2,product-dbeaver-ce,product-dbeaver-eclipse-ce package
```

Without `local-p2`, Maven uses the published dependency repositories. The Eclipse P2 repository
is not changed by this profile.

## Modules:

### [org.jkiss.utils](modules%2Forg.jkiss.utils)

Various utilities (similar to Apache Commons and Google Guava).  

For an Eclipse PDE workspace launch, run `mvn -pl :org.jkiss.utils -am generate-resources`
from this repository and refresh the bundle before launching. This generates the
release-version resource used by both Maven and PDE. Regenerate it after a release
version change or after cleaning the Maven output.

#### Maven:
```xml
    <dependency>
      <groupId>com.dbeaver.common</groupId>
      <artifactId>org.jkiss.utils</artifactId>
      <version>2.5.0</version>
    </dependency>
```

### [com.dbeaver.jdbc.api](modules%2Fcom.dbeaver.jdbc.api)

Base module for custom JDBC drivers development.  
Contains utility classes and classes implementing JDBC interfaces for 
driver, connection, statements, result sets and metadata read. 

#### Maven:
```xml
    <dependency>
      <groupId>com.dbeaver.common</groupId>
      <artifactId>com.dbeaver.jdbc.api</artifactId>
      <version>2.5.0</version>
    </dependency>
```

### [com.dbeaver.rpc](modules%2Fcom.dbeaver.rpc)

Simple RPC client-server implementation.

#### Maven:
```xml
    <dependency>
      <groupId>com.dbeaver.common</groupId>
      <artifactId>com.dbeaver.rpc</artifactId>
      <version>2.5.0</version>
    </dependency>
```
