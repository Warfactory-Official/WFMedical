@Library('wf-ci') _

wfBuild(
    repo: 'WFMedical',
    upstream: ['WfLib/main', 'Advanced-Hitbox-Framework/main', 'GemRender/main'],
    await: ['WfLib/main', 'Advanced-Hitbox-Framework/main', 'GemRender/main'],
    jdk: '21',
    branches: ['neoforge-1.21.1'],
    build: 'build --no-daemon --stacktrace',
    publish: 'publish --no-daemon --stacktrace',
    version: [branches: ['main'], key: 'mod_version', modIdKey: 'mod_id', jdk: '21', artifact: 'versions/1.21.1-neoforge/build/libs/@MOD_ID@-@VERSION@.jar'],
    tagRolling: [
        tag: 'wf', jdk: '21', build: 'build -x test --no-daemon',
        stage: 'cp "$(find versions/1.21.1-neoforge/build/libs -maxdepth 1 -name \'*.jar\' ! -name \'*-sources*\' ! -name \'*-slim*\' ! -name \'*-dev*\' | head -1)" wfmedical.jar',
        filesCmd: 'echo wfmedical.jar',
    ],
)
