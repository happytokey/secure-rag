-- doc_chunk 上冗余的 ACL 必须与 doc 表一致；期望返回 0 行
SELECT d.title, d.dept_id AS doc_dept, c.dept_id AS chunk_dept,
       d.security_level AS doc_lvl, c.security_level AS chunk_lvl, count(*) AS chunks
FROM doc_chunk c JOIN doc d ON d.id = c.doc_id
WHERE c.dept_id IS DISTINCT FROM d.dept_id OR c.security_level <> d.security_level
GROUP BY 1,2,3,4,5 ORDER BY 1;
