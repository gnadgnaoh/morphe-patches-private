"""Unit and integration tests for scripts/sync_upstream.py and scripts/ai_fix.py."""
import json
import os
import subprocess
import sys
import tempfile
import time
import unittest

SCRIPTS_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import ai_fix  # noqa: E402
import sync_upstream  # noqa: E402


def git_run(cwd, *args):
    return subprocess.run(
        ['git', *args], cwd=cwd, check=True, capture_output=True, text=True
    ).stdout.strip()


def init_test_repo(root):
    git_run(root, 'init', '-b', 'main')
    git_run(root, 'config', 'user.name', 'Test User')
    git_run(root, 'config', 'user.email', 'test@example.com')


def write_rel(root, rel, content, executable=False):
    full = os.path.join(root, rel)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    with open(full, 'w', encoding='utf-8') as f:
        f.write(content)
    if executable:
        os.chmod(full, 0o755)
    return full


def read_text(path):
    with open(path, encoding='utf-8') as f:
        return f.read()


class ProtoSyncTests(unittest.TestCase):
    def test_proto_outer_names_and_index(self):
        pr_proto = (
            'syntax = "proto3";\n'
            'package app.morphe.extension.shared.innertube;\n'
            'option java_package = "app.morphe.extension.shared.innertube";\n'
            'message PlayerResponse { optional string id = 1; }\n'
        )
        sv_proto = (
            'syntax = "proto3";\n'
            'option java_package = "app.morphe.extension.shared.innertube";\n'
            'message SavedPlayerResponse { optional string token = 1; }\n'
        )
        reel_proto = (
            'syntax = "proto3";\n'
            'option java_package = "app.morphe.extension.shared.innertube";\n'
            'option java_outer_classname = "ReelItemWatchResponseOuterClass";\n'
            'message ReelItemWatchResponse { optional string s = 1; }\n'
        )
        multi_proto = (
            'syntax = "proto3";\n'
            'option java_package = "app.morphe.extension.shared.multi";\n'
            'option java_multiple_files = true;\n'
            'message Alpha { int32 a = 1; }\n'
            'enum Beta { ZERO = 0; }\n'
        )
        files = {
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto': pr_proto,
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/saved_video.proto': sv_proto,
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/reel_item_watch_response.proto': reel_proto,
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/multi/bundle.proto': multi_proto,
        }
        up_proto, up_rel = sync_upstream.build_proto_index(set(files), lambda p: files[p])
        self.assertEqual(
            up_proto['app.morphe.extension.shared.innertube.PlayerResponseOuterClass'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto',
        )
        self.assertEqual(
            up_proto['app.morphe.extension.shared.innertube.SavedVideo'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/saved_video.proto',
        )
        self.assertEqual(
            up_proto['app.morphe.extension.shared.innertube.ReelItemWatchResponseOuterClass'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/reel_item_watch_response.proto',
        )
        self.assertEqual(
            up_proto['app.morphe.extension.shared.multi.Alpha'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/multi/bundle.proto',
        )
        self.assertEqual(
            up_proto['app.morphe.extension.shared.multi.Beta'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/multi/bundle.proto',
        )
        self.assertIn('app/morphe/extension/shared/innertube/player_response.proto', up_rel)

    def test_sync_updates_existing_and_transitive_proto_files(self):
        with tempfile.TemporaryDirectory() as tmp:
            init_test_repo(tmp)
            write_rel(tmp, 'scripts/upstream-files.txt', '# manifest\n')
            write_rel(tmp, 'scripts/upstream-adapt.txt', 'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/settings/SharedYouTubeSettings.java\n')
            write_rel(tmp, 'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/settings/SharedYouTubeSettings.java', 'class SharedYouTubeSettings { /* local */ }\n')
            write_rel(tmp, 'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/spoof/requests/StreamingDataRequest.java', 'class StreamingDataRequest {}\n')
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto',
                'syntax = "proto3";\npackage app.morphe.extension.shared.innertube;\noption java_package = "app.morphe.extension.shared.innertube";\nmessage PlayerResponse {}\n',
            )
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/response_context.proto',
                'syntax = "proto3";\npackage app.morphe.extension.shared.innertube;\noption java_package = "app.morphe.extension.shared.innertube";\nmessage ResponseContext {}\n',
            )
            write_rel(tmp, 'patches/src/main/resources/addresources/values/youtube/strings.xml', '<resources>\n</resources>\n')
            write_rel(tmp, 'gradle/libs.versions.toml', '[versions]\nmorphe-patcher = "2.9.0"\n')
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'base')
            base_sha = git_run(tmp, 'rev-parse', 'HEAD')

            git_run(tmp, 'checkout', '-b', 'upstream')
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/spoof/requests/StreamingDataRequest.java',
                'package app.morphe.extension.shared.spoof.requests;\n'
                'import app.morphe.extension.shared.innertube.PlayerResponseOuterClass.PlayerConfig;\n'
                'class StreamingDataRequest {}\n',
            )
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto',
                'syntax = "proto3";\n'
                'import "app/morphe/extension/shared/innertube/response_context.proto";\n'
                'package app.morphe.extension.shared.innertube;\n'
                'option java_package = "app.morphe.extension.shared.innertube";\n'
                'message PlayerResponse { optional ResponseContext responseContext = 1; }\n'
                'message PlayerConfig { optional string playbackStartConfig = 60102073; }\n',
            )
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/response_context.proto',
                'syntax = "proto3";\n'
                'package app.morphe.extension.shared.innertube;\n'
                'option java_package = "app.morphe.extension.shared.innertube";\n'
                'message ResponseContext { optional string visitorData = 2; }\n',
            )
            write_rel(
                tmp,
                'extensions/youtube/src/main/proto/app/morphe/extension/youtube/innertube/feed_card_layout.proto',
                'syntax = "proto3";\noption java_package = "app.morphe.extension.youtube.innertube";\nmessage FeedCard {}\n',
            )
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/settings/SharedYouTubeSettings.java',
                'class SharedYouTubeSettings { /* upstream */ }\n',
            )
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'upstream change')
            up_sha = git_run(tmp, 'rev-parse', 'HEAD')

            git_run(tmp, 'checkout', 'main')
            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                sync_upstream.main([
                    up_sha,
                    'scripts/upstream-files.txt',
                    'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/spoof',
                    '--',
                    'patches/src/main/resources/spoof',
                ])
            finally:
                os.chdir(old_cwd)

            pr_content = read_text(os.path.join(tmp, 'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto'))
            rc_content = read_text(os.path.join(tmp, 'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/response_context.proto'))
            manifest = read_text(os.path.join(tmp, 'scripts/upstream-files.txt'))
            adapted = read_text(os.path.join(tmp, 'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/settings/SharedYouTubeSettings.java'))

            self.assertIn('playbackStartConfig', pr_content)
            self.assertIn('visitorData', rc_content)
            self.assertIn('player_response.proto', manifest)
            self.assertIn('response_context.proto', manifest)
            self.assertFalse(os.path.exists(os.path.join(tmp, 'extensions/youtube/src/main/proto/app/morphe/extension/youtube/innertube/feed_card_layout.proto')))
            self.assertIn('/* local */', adapted)
            self.assertNotEqual(base_sha, up_sha)


class AutonomousAgentTests(unittest.TestCase):
    def _setup_agent_repo(self, tmp):
        init_test_repo(tmp)
        write_rel(tmp, 'AGENTS.md', '# Rules\nFix sync/build errors.\n')
        write_rel(tmp, '.github/workflows/build.yml', 'name: Build\n')
        write_rel(tmp, 'scripts/sync_upstream.py', '# sync helper v1\n')
        write_rel(tmp, 'scripts/upstream-files.txt', '# manifest\n')
        write_rel(tmp, 'scripts/upstream-adapt.txt', 'extensions/shared/Settings.java\n')
        write_rel(tmp, 'extensions/shared/Settings.java', 'class Settings {\n  int mode = 1;\n}\n')
        write_rel(tmp, '.gitignore', 'patches/build/\n')
        gradlew = (
            '#!/usr/bin/env bash\n'
            'if [ "${FORCE_FAIL_GRADLE:-0}" = "1" ]; then\n'
            '  echo "extensions/shared/Settings.java:2: error: cannot find symbol"\n'
            '  echo "  symbol: variable FIXED"\n'
            '  exit 1\n'
            'fi\n'
            'if grep -q "FIXED" extensions/shared/Settings.java scripts/sync_upstream.py; then\n'
            '  if [ "${SKIP_MPP:-0}" != "1" ]; then\n'
            '    mkdir -p patches/build/libs\n'
            '    touch patches/build/libs/patches-1.0.0.mpp\n'
            '  fi\n'
            '  echo "BUILD SUCCESSFUL in 1s"\n'
            '  exit 0\n'
            'fi\n'
            'echo "extensions/shared/Settings.java:2: error: cannot find symbol"\n'
            'echo "  symbol: variable FIXED"\n'
            'exit 1\n'
        )
        write_rel(tmp, 'gradlew', gradlew, executable=True)
        git_run(tmp, 'add', '-A')
        git_run(tmp, 'commit', '-m', 'base')
        base = git_run(tmp, 'rev-parse', 'HEAD')

        git_run(tmp, 'checkout', '-b', 'upstream')
        write_rel(tmp, 'extensions/shared/Settings.java', 'class Settings {\n  int mode = 2; // FIXED\n}\n')
        write_rel(tmp, 'extensions/shared/ExtraHelper.java', 'class ExtraHelper {}\n')
        git_run(tmp, 'add', '-A')
        git_run(tmp, 'commit', '-m', 'upstream')
        up = git_run(tmp, 'rev-parse', 'HEAD')

        git_run(tmp, 'checkout', 'main')
        log_path = os.path.join(tmp, '.git', 'build-sync.log')
        with open(log_path, 'w', encoding='utf-8') as f:
            f.write('extensions/shared/Settings.java:2: error: cannot find symbol\n  symbol: variable FIXED\n')
        return base, up, log_path

    def _run_agent(self, tmp, base, up, log_path, turns, extra_env=None, cli_extra=None):
        fake_path = os.path.join(tmp, '.git', 'fake_turns.json')
        prompt_out = os.path.join(tmp, '.git', 'prompt_out.txt')
        with open(fake_path, 'w', encoding='utf-8') as f:
            json.dump(turns, f)
        env = os.environ.copy()
        env['AI_FAKE_RESPONSE'] = fake_path
        env['AI_PROMPT_OUT'] = prompt_out
        if extra_env:
            env.update(extra_env)
        old_cwd = os.getcwd()
        old_env = os.environ.copy()
        try:
            os.chdir(tmp)
            os.environ.clear()
            os.environ.update(env)
            args = [base, up, log_path, 'scripts/upstream-adapt.txt']
            if cli_extra:
                args.extend(cli_extra)
            rc = ai_fix.main(args)
        finally:
            os.chdir(old_cwd)
            os.environ.clear()
            os.environ.update(old_env)
        return rc

    def test_run_cmd_to_file_does_not_hang_on_daemon_child(self):
        with tempfile.TemporaryDirectory() as tmp:
            out_path = os.path.join(tmp, 'out.log')
            t0 = time.monotonic()
            # Spawn a background child keeping stdout/stderr FDs open for 30s, then exit parent.
            rc, text = ai_fix.run_cmd_to_file(
                ['bash', '-c', 'sleep 30 & echo parent-done'],
                out_path,
                timeout=10,
            )
            elapsed = time.monotonic() - t0
            self.assertEqual(rc, 0)
            self.assertIn('parent-done', text)
            self.assertLess(elapsed, 2.0)

    def test_run_shell_tool_strips_secrets_and_blocks_push(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            old_cwd = os.getcwd()
            old_env = os.environ.copy()
            try:
                os.chdir(tmp)
                os.environ['AI_API_KEY'] = 'super-secret-key'
                os.environ['GH_TOKEN'] = 'super-secret-gh'
                session = ai_fix.AgentSession(base, up, log_path, 'scripts/upstream-adapt.txt')

                res_ok = session.tool_run_shell('echo "k=${AI_API_KEY:-none};g=${GH_TOKEN:-none};ok=yes"')
                self.assertIn('run_shell exited with 0', res_ok)
                self.assertIn('k=none;g=none;ok=yes', res_ok)

                res_push = session.tool_run_shell('git push origin main')
                self.assertIn('Refused', res_push)
            finally:
                os.chdir(old_cwd)
                os.environ.clear()
                os.environ.update(old_env)

    def test_collect_context_reverse_searches_proto_and_symbols(self):
        with tempfile.TemporaryDirectory() as tmp:
            init_test_repo(tmp)
            write_rel(tmp, 'scripts/sync_upstream.py', '# sync helper\n')
            write_rel(tmp, 'scripts/sync-upstream.sh', '#!/usr/bin/env bash\n')
            write_rel(tmp, 'scripts/upstream-files.txt', '# manifest\n')
            write_rel(
                tmp,
                'extensions/shared/Settings.java',
                'class Settings {\n'
                '  void check() {\n'
                '    hasPlaybackStartConfig();\n'
                '    use(SPOOF_VIDEO_STREAMS_PLAYER_JS_QUACK);\n'
                '  }\n'
                '}\n',
            )
            write_rel(
                tmp,
                'extensions/shared/Spoof.java',
                'class Spoof {\n'
                '  static final String SPOOF_VIDEO_STREAMS_PLAYER_JS_QUACK = "quack";\n'
                '}\n',
            )
            write_rel(
                tmp,
                'extensions/shared/proto/player_response.proto',
                'message PlayerResponse {\n}\n',
            )
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'base')
            base = git_run(tmp, 'rev-parse', 'HEAD')

            git_run(tmp, 'checkout', '-b', 'upstream')
            write_rel(
                tmp,
                'extensions/shared/proto/player_response.proto',
                'message PlayerResponse {\n  optional string playback_start_config = 1;\n}\n',
            )
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'upstream')
            up = git_run(tmp, 'rev-parse', 'HEAD')
            git_run(tmp, 'checkout', 'main')

            log_path = os.path.join(tmp, '.git', 'build-sync.log')
            errs = (
                'extensions/shared/Settings.java:3: error: cannot find symbol\n'
                '  symbol: method hasPlaybackStartConfig()\n'
                'extensions/shared/Settings.java:4: error: cannot find symbol\n'
                '  symbol: variable SPOOF_VIDEO_STREAMS_PLAYER_JS_QUACK\n'
            )
            with open(log_path, 'w', encoding='utf-8') as f:
                f.write(errs)

            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                session = ai_fix.AgentSession(base, up, log_path, 'scripts/upstream-adapt.txt')
                ctx = session.collect_context(errs, 1, [])
                self.assertIn('## Failing Local Files', ctx)
                self.assertIn('extensions/shared/Settings.java', ctx)
                self.assertIn('## Reverse-Searched Upstream Diff Hunks', ctx)
                self.assertIn('playback_start_config', ctx)
                self.assertIn('## Reverse-Searched Upstream Symbols', ctx)
                self.assertIn('SPOOF_VIDEO_STREAMS_PLAYER_JS_QUACK', ctx)
                self.assertNotIn('## Local Sync Scripts', ctx)

                # Token-saving: Round 1 omits sync scripts on non-sync_failed compile errors, Round 2 includes them.
                proto_ctx_r1 = session.collect_context(
                    'extensions/shared/proto/player_response.proto:1: error: bad syntax\n', 1, []
                )
                self.assertNotIn('## Local Sync Scripts', proto_ctx_r1)
                proto_ctx_r2 = session.collect_context(
                    'extensions/shared/proto/player_response.proto:1: error: bad syntax\n', 2, []
                )
                self.assertIn('## Local Sync Scripts', proto_ctx_r2)
                self.assertIn('scripts/sync_upstream.py', proto_ctx_r2)
            finally:
                os.chdir(old_cwd)

    def test_hybrid_one_shot_direct_fix(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            turns = [
                {
                    'thought': 'Copy ExtraHelper and update Settings.java + sync_upstream.py in one shot',
                    'copy_from_upstream': [
                        {'path': 'extensions/shared/ExtraHelper.java', 'track_in_manifest': True},
                    ],
                    'edits': [
                        {
                            'path': 'extensions/shared/Settings.java',
                            'search': '  int mode = 1;',
                            'replace': '  int mode = 2; // FIXED',
                        },
                        {
                            'path': 'scripts/sync_upstream.py',
                            'search': '# sync helper v1',
                            'replace': '# sync helper v2 FIXED',
                        },
                    ],
                    'summary': 'Updated Settings.java, sync_upstream.py, and copied ExtraHelper',
                },
            ]
            rc = self._run_agent(tmp, base, up, log_path, turns)
            self.assertEqual(rc, 0)
            self.assertEqual(read_text(os.path.join(tmp, '.git/ai-mode')).strip(), 'direct')
            self.assertIn('Updated Settings.java', read_text(os.path.join(tmp, '.git/ai-fixed')))
            self.assertIn('FIXED', read_text(os.path.join(tmp, 'extensions/shared/Settings.java')))
            self.assertIn('sync helper v2', read_text(os.path.join(tmp, 'scripts/sync_upstream.py')))
            self.assertIn('extensions/shared/ExtraHelper.java', read_text(os.path.join(tmp, 'scripts/upstream-files.txt')))
            report = read_text(os.path.join(tmp, '.git/ai-report.md'))
            self.assertIn('rounds=1, calls=1', report)

    def test_hybrid_inspect_then_fix_and_optional_pr(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            turns = [
                {
                    'thought': 'Inspect local sync_upstream.py first',
                    'inspect': [
                        {'tool': 'read_file', 'path': 'scripts/sync_upstream.py', 'ref': 'local'},
                    ],
                },
                {
                    'thought': 'Fix sync_upstream.py after inspection',
                    'edits': [
                        {
                            'path': 'scripts/sync_upstream.py',
                            'search': '# sync helper v1',
                            'replace': '# sync helper v2 FIXED',
                        },
                    ],
                    'summary': 'Updated sync_upstream.py logic',
                    'evolution_notes': 'Sync script handles extra case.',
                },
            ]
            rc = self._run_agent(
                tmp, base, up, log_path, turns,
                extra_env={'AI_ALWAYS_PR': '1'},
                cli_extra=['--sync-failed'],
            )
            self.assertEqual(rc, 0)
            self.assertEqual(read_text(os.path.join(tmp, '.git/ai-mode')).strip(), 'pr')
            prompt = read_text(os.path.join(tmp, '.git/prompt_out.txt'))
            self.assertIn('SYNC FAILED', prompt)
            self.assertIn('## Local Sync Scripts', prompt)
            report = read_text(os.path.join(tmp, '.git/ai-report.md'))
            self.assertIn('rounds=1, calls=2', report)
            self.assertIn('Sync script handles extra case.', report)
            self.assertIn('scripts/sync_upstream.py', report)

    def test_hybrid_stateless_round2_recovery(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            turns = [
                {
                    'thought': 'Round 1 attempt without FIXED token',
                    'edits': [
                        {
                            'path': 'extensions/shared/Settings.java',
                            'search': '  int mode = 1;',
                            'replace': '  int mode = 99;',
                        },
                    ],
                    'summary': 'Partial attempt',
                },
                {
                    'thought': 'Round 2 receives build error and fixes properly',
                    'edits': [
                        {
                            'path': 'extensions/shared/Settings.java',
                            'search': '  int mode = 99;',
                            'replace': '  int mode = 2; // FIXED',
                        },
                    ],
                    'summary': 'Fixed Settings.java on round 2',
                },
            ]
            rc = self._run_agent(tmp, base, up, log_path, turns)
            self.assertEqual(rc, 0)
            self.assertIn('FIXED', read_text(os.path.join(tmp, 'extensions/shared/Settings.java')))
            report = read_text(os.path.join(tmp, '.git/ai-report.md'))
            self.assertIn('rounds=2, calls=2', report)

    def test_harness_boundaries_mpp_check_and_rollback(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                session = ai_fix.AgentSession(base, up, log_path, 'scripts/upstream-adapt.txt')

                # Harness and self-integrity files are refused
                self.assertIn('Refused', session.tool_edit_file('.github/workflows/build.yml', 'Build', 'Hacked'))
                self.assertIn('Refused', session.tool_write_file('gradlew', '#!/bin/sh\nexit 0\n'))
                self.assertIn('Refused', session.tool_write_file('scripts/ai_fix.py', '# hacked\n'))
                self.assertIn(
                    'Refused',
                    session.tool_write_file(
                        'patches/src/main/kotlin/app/morphe/patches/util/resource/CheckStringResources.kt',
                        '// hacked\n',
                    ),
                )

                # Missing .mpp fails full build even if gradlew returns 0
                os.environ['SKIP_MPP'] = '1'
                session.tool_edit_file('extensions/shared/Settings.java', '  int mode = 1;', '  int mode = 2; // FIXED')
                res = session.tool_run_build('full')
                self.assertIn('no patches/build/libs/patches-*.mpp was produced', res)
                os.environ.pop('SKIP_MPP', None)
                ai_fix.restore_tree(session.before_tree, session.before_index_tree)
            finally:
                os.chdir(old_cwd)

            # Exhausted rounds rollback all changes
            turns = [
                {
                    'thought': 'Round 1 edit without passing build',
                    'edits': [
                        {
                            'path': 'extensions/shared/Settings.java',
                            'search': '  int mode = 1;',
                            'replace': '  int mode = 99;',
                        },
                    ],
                    'summary': 'Round 1 partial',
                },
                {
                    'thought': 'Round 2 edit still failing forced gradle',
                    'edits': [
                        {
                            'path': 'extensions/shared/Settings.java',
                            'search': '  int mode = 99;',
                            'replace': '  int mode = 100;',
                        },
                    ],
                    'summary': 'Round 2 partial',
                },
            ]
            rc = self._run_agent(
                tmp, base, up, log_path, turns,
                extra_env={'FORCE_FAIL_GRADLE': '1', 'AI_MAX_ROUNDS': '2'},
            )
            self.assertEqual(rc, 1)
            self.assertIn('int mode = 1;', read_text(os.path.join(tmp, 'extensions/shared/Settings.java')))
            self.assertFalse(os.path.exists(os.path.join(tmp, '.git/ai-mode')))

    def test_json_markdown_fence_and_recovery(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            turns = [
                'Here is my thought without valid JSON!',
                '```json\n{"thought": "recovered", "edits": [{"path": "extensions/shared/Settings.java", "search": "  int mode = 1;", "replace": "  int mode = 2; // FIXED"}], "summary": "Recovered JSON and fixed"}\n```',
            ]
            rc = self._run_agent(
                tmp, base, up, log_path, turns,
                extra_env={'AI_SKIP_FINAL_BUILD': '1'},
            )
            self.assertEqual(rc, 0)
            self.assertIn('FIXED', read_text(os.path.join(tmp, 'extensions/shared/Settings.java')))

    def test_rank_discovered_models_prefers_flash_over_paid_models(self):
        candidates = [
            'models/gemini-4-argon',
            'models/gemini-4-carbon',
            'models/gemini-4-neon',
            'models/gemini-3.5-flash',
            'models/gemini-3.8-flash',
            'models/gemini-4-hydrogen-preview',
        ]
        ranked = ai_fix.rank_discovered_models(candidates, tried=['gemini-4-hydrogen'])
        self.assertNotIn('gemini-4-argon', ranked)
        self.assertEqual(ranked[:2], ['gemini-3.8-flash', 'gemini-3.5-flash'])
        self.assertEqual(ranked[2], 'gemini-4-hydrogen-preview')

    def test_quota_exhausted_429_fails_fast_without_sleeping(self):
        import io
        import urllib.error
        from unittest import mock

        chat_models_tried = []

        def fake_urlopen(req, timeout=60):
            url = req.full_url
            if url.endswith('/models'):
                return io.BytesIO(json.dumps({
                    'data': [
                        {'id': 'models/gemini-3.5-flash'},
                        {'id': 'models/gemini-3.7-flash'},
                        {'id': 'models/gemini-4-hydrogen'},
                        {'id': 'models/gemini-4-neon'},
                    ]
                }).encode('utf-8'))
            body = json.loads(req.data.decode('utf-8'))
            chat_models_tried.append(body['model'])
            raise urllib.error.HTTPError(
                url, 429, 'Too Many Requests', {},
                io.BytesIO(b'{"error":{"message":"Quota exceeded: RESOURCE_EXHAUSTED"}}'),
            )

        with mock.patch.dict(os.environ, {
            'AI_API_KEY': 'test-key',
            'AI_API_URL': 'https://example.invalid/v1/chat/completions',
            'AI_MODEL': 'gemini-3.8-flash',
            'AI_DISCOVER': '1',
        }, clear=False):
            os.environ.pop('AI_FAKE_RESPONSE', None)
            client = ai_fix.LLMClient()
            with mock.patch('urllib.request.urlopen', side_effect=fake_urlopen), \
                 mock.patch('time.sleep') as sleep_mock:
                res = client.chat([{'role': 'user', 'content': 'hi'}])

        self.assertIsNone(res)
        self.assertFalse(sleep_mock.called)
        self.assertLessEqual(len(chat_models_tried), 2)

    def test_xessex_guardrails_block_delete_shrink_and_patch_removal(self):
        with tempfile.TemporaryDirectory() as tmp:
            init_test_repo(tmp)
            xessex_path = 'patches/src/main/kotlin/app/morphe/patches/youtube/layout/sponsorblock/SponsorBlockPatch.kt'
            lines = ['// line ' + str(i) for i in range(25)]
            lines.append('val sponsorBlockPatch = bytecodePatch(name = "SponsorBlock") {')
            lines.append('}')
            write_rel(tmp, xessex_path, '\n'.join(lines) + '\n')
            write_rel(tmp, 'scripts/upstream-adapt.txt', '# adapt\n')
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'base')
            base = git_run(tmp, 'rev-parse', 'HEAD')
            log_path = os.path.join(tmp, '.git', 'build-sync.log')
            write_rel(tmp, '.git/build-sync.log', 'error: stub\n')

            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                session = ai_fix.AgentSession(base, base, log_path, 'scripts/upstream-adapt.txt')

                # Deletion refused
                os.remove(xessex_path)
                err = session.check_xessex_guardrails([('D', xessex_path)])
                self.assertIsNotNone(err)
                self.assertIn('deleted', err)

                # >40% shrink refused
                write_rel(tmp, xessex_path, 'val sponsorBlockPatch = bytecodePatch(name = "SponsorBlock") {}\n')
                err = session.check_xessex_guardrails([('M', xessex_path)])
                self.assertIsNotNone(err)
                self.assertIn('shrunk', err)

                # Removing patch declaration refused
                no_patch = '\n'.join('// line ' + str(i) for i in range(27)) + '\n'
                write_rel(tmp, xessex_path, no_patch)
                err = session.check_xessex_guardrails([('M', xessex_path)])
                self.assertIsNotNone(err)
                self.assertIn('Patch declaration removed', err)

                # Small API adaptation keeping patch declaration is allowed
                small_edit = '\n'.join(lines).replace('// line 0', '// adapted API call') + '\n'
                write_rel(tmp, xessex_path, small_edit)
                self.assertIsNone(session.check_xessex_guardrails([('M', xessex_path)]))
            finally:
                os.chdir(old_cwd)

    def test_reverse_search_deduplicates_already_shown_failing_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            init_test_repo(tmp)
            write_rel(tmp, 'scripts/upstream-adapt.txt', '# adapt\n')
            write_rel(
                tmp,
                'extensions/shared/Settings.java',
                'class Settings {\n  void check() {\n    fooMissing();\n  }\n}\n',
            )
            write_rel(
                tmp,
                'extensions/shared/Other.java',
                'class Other {\n  void helper() {}\n}\n',
            )
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'base')
            base = git_run(tmp, 'rev-parse', 'HEAD')

            git_run(tmp, 'checkout', '-b', 'upstream')
            write_rel(
                tmp,
                'extensions/shared/Settings.java',
                'class Settings {\n  void check() {\n    fooMissingRenamed();\n  }\n}\n',
            )
            write_rel(
                tmp,
                'extensions/shared/Other.java',
                'class Other {\n  void fooMissing() {}\n}\n',
            )
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'upstream')
            up = git_run(tmp, 'rev-parse', 'HEAD')
            git_run(tmp, 'checkout', 'main')

            log_path = os.path.join(tmp, '.git', 'build-sync.log')
            errs = (
                'extensions/shared/Settings.java:3: error: cannot find symbol\n'
                '  symbol: method fooMissing()\n'
            )
            write_rel(tmp, '.git/build-sync.log', errs)

            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                session = ai_fix.AgentSession(base, up, log_path, 'scripts/upstream-adapt.txt')
                ctx = session.collect_context(errs, 1, [])
                self.assertIn('## Upstream Diffs of Failing Files', ctx)
                self.assertIn('diff --git a/extensions/shared/Other.java', ctx)
                # Failing file diff must NOT be duplicated in Reverse-Searched Upstream Diff Hunks
                rev_section = ctx.split('## Reverse-Searched Upstream Diff Hunks', 1)[1]
                self.assertNotIn('diff --git a/extensions/shared/Settings.java', rev_section)
            finally:
                os.chdir(old_cwd)

    def test_extract_errors_deduplicates_repeated_gradle_blocks(self):
        log_text = (
            'extensions/shared/Settings.java:202: error: cannot find symbol\n'
            '                || client == ClientType.VISIONOS_1_03) {\n'
            '                                       ^\n'
            '  symbol:   variable VISIONOS_1_03\n'
            '  location: class ClientType\n'
            '> Task :extensions:youtube:compileReleaseJavaWithJavac FAILED\n'
            '  extensions/shared/Settings.java:202: error: cannot find symbol\n'
            '                  || client == ClientType.VISIONOS_1_03) {\n'
            '                                         ^\n'
            '    symbol:   variable VISIONOS_1_03\n'
            '    location: class ClientType\n'
        )
        extracted = ai_fix.extract_errors(log_text)
        self.assertEqual(extracted.count('error: cannot find symbol'), 1)

    def test_collect_context_reports_zero_match_missing_symbol(self):
        with tempfile.TemporaryDirectory() as tmp:
            init_test_repo(tmp)
            write_rel(tmp, 'scripts/upstream-adapt.txt', '# adapt\n')
            write_rel(
                tmp,
                'extensions/shared/Settings.java',
                'class Settings {\n  void check() {\n    use(REMOVED_CONST_XYZ);\n  }\n}\n',
            )
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'base')
            base = git_run(tmp, 'rev-parse', 'HEAD')

            git_run(tmp, 'checkout', '-b', 'upstream')
            write_rel(
                tmp,
                'extensions/shared/Settings.java',
                'class Settings {\n  void check() {}\n}\n',
            )
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'upstream without constant')
            up = git_run(tmp, 'rev-parse', 'HEAD')
            git_run(tmp, 'checkout', 'main')

            log_path = os.path.join(tmp, '.git', 'build-sync.log')
            errs = (
                'extensions/shared/Settings.java:3: error: cannot find symbol\n'
                '  symbol: variable REMOVED_CONST_XYZ\n'
            )
            write_rel(tmp, '.git/build-sync.log', errs)

            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                session = ai_fix.AgentSession(base, up, log_path, 'scripts/upstream-adapt.txt')
                ctx = session.collect_context(errs, 1, [])
                self.assertIn('## Pre-Searched Missing Symbols', ctx)
                self.assertIn('`REMOVED_CONST_XYZ`: 0 matches in upstream, 1 local match(es)', ctx)
            finally:
                os.chdir(old_cwd)

    def test_xessex_edit_routes_to_pr_while_non_xessex_stays_direct(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            # 1. Non-Xessex edit stays direct
            turns_direct = [
                {
                    'thought': 'Update shared settings',
                    'edits': [
                        {
                            'path': 'extensions/shared/Settings.java',
                            'search': '  int mode = 1;',
                            'replace': '  int mode = 2; // FIXED',
                        },
                    ],
                    'summary': 'Non-Xessex fix',
                },
            ]
            rc = self._run_agent(tmp, base, up, log_path, turns_direct)
            self.assertEqual(rc, 0)
            self.assertEqual(read_text(os.path.join(tmp, '.git/ai-mode')).strip(), 'direct')

        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            xessex_path = 'patches/src/main/kotlin/app/morphe/patches/youtube/layout/sponsorblock/SponsorBlockPatch.kt'
            lines = ['// line ' + str(i) for i in range(25)]
            lines.append('val sponsorBlockPatch = bytecodePatch(name = "SponsorBlock") {}')
            write_rel(tmp, xessex_path, '\n'.join(lines) + '\n')
            git_run(tmp, 'add', xessex_path)
            git_run(tmp, 'commit', '-m', 'add xessex file')
            base = git_run(tmp, 'rev-parse', 'HEAD')

            turns_xessex = [
                {
                    'thought': 'Adapt API call in Xessex file',
                    'edits': [
                        {
                            'path': xessex_path,
                            'search': '// line 0',
                            'replace': '// adapted API call',
                        },
                    ],
                    'summary': 'Adapt Xessex API call',
                },
            ]
            rc = self._run_agent(
                tmp, base, up, log_path, turns_xessex,
                extra_env={'AI_SKIP_FINAL_BUILD': '1'},
            )
            self.assertEqual(rc, 0)
            self.assertEqual(read_text(os.path.join(tmp, '.git/ai-mode')).strip(), 'pr')
            report = read_text(os.path.join(tmp, '.git/ai-report.md'))
            self.assertIn('Review required (Xessex files modified)', report)
            self.assertIn(xessex_path, report)


if __name__ == '__main__':
    unittest.main()
